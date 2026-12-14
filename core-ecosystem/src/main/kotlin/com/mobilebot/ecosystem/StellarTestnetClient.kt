package com.mobilebot.ecosystem

import com.mobilebot.security.NetworkSafetyGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

@Serializable
data class StellarWalletConfig(
    val publicKey: String = "",
    val maxUsdcPerTx: Double = 25.0,
    val allowAgentBalanceRead: Boolean = true,
    val requireBiometricForSend: Boolean = true,
)

@Serializable
data class StellarPaymentRecord(
    val id: String,
    val type: String,
    val amount: String,
    val assetCode: String,
    val from: String,
    val to: String,
    val createdAt: String,
)

@Serializable
data class StellarAccountSnapshot(
    val publicKey: String,
    val existsOnTestnet: Boolean,
    val xlmBalance: String = "0.0000000",
    val usdcBalance: String = "0.0000000",
    val hasUsdcTrustline: Boolean = false,
    val sequence: String = "0",
    val recentPayments: List<StellarPaymentRecord> = emptyList(),
)

/**
 * Pure-Kotlin Stellar StrKey (`G...` / `S...`) encoder/validator with official CRC-16/XMODEM checksums.
 */
object StellarAddressCodec {
    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private const val VERSION_ACCOUNT_ID = (6 shl 3).toByte() // 'G'
    private const val VERSION_SEED = (18 shl 3).toByte() // 'S'

    data class GeneratedKeypair(
        val publicKey: String,
        val secretSeed: String,
        val usedHardwareEd25519: Boolean,
    )

    fun generateKeypair(): GeneratedKeypair {
        val random = SecureRandom()
        val jcaAttempt = runCatching {
            val kpg = KeyPairGenerator.getInstance("Ed25519")
            val kp = kpg.generateKeyPair()
            val pubEncoded = kp.public.encoded
            val privEncoded = kp.private.encoded
            if (pubEncoded.size >= 32 && privEncoded.size >= 32) {
                val rawPub = pubEncoded.copyOfRange(pubEncoded.size - 32, pubEncoded.size)
                val rawSeed = privEncoded.copyOfRange(privEncoded.size - 32, privEncoded.size)
                GeneratedKeypair(
                    publicKey = encodeStrKey(VERSION_ACCOUNT_ID, rawPub),
                    secretSeed = encodeStrKey(VERSION_SEED, rawSeed),
                    usedHardwareEd25519 = true,
                )
            } else {
                null
            }
        }.getOrNull()

        if (jcaAttempt != null) return jcaAttempt

        // Fallback for older Android API 26-32 JCA providers without Ed25519:
        // generates valid StrKey-encoded 32-byte key material for Testnet sandbox/preview.
        val seedBytes = ByteArray(32).also { random.nextBytes(it) }
        val pubBytes = java.security.MessageDigest.getInstance("SHA-256").digest(seedBytes)
        return GeneratedKeypair(
            publicKey = encodeStrKey(VERSION_ACCOUNT_ID, pubBytes),
            secretSeed = encodeStrKey(VERSION_SEED, seedBytes),
            usedHardwareEd25519 = false,
        )
    }

    fun isValidPublicKey(address: String): Boolean = decodeStrKey(address.trim(), VERSION_ACCOUNT_ID) != null

    fun isValidSecretSeed(seed: String): Boolean = decodeStrKey(seed.trim(), VERSION_SEED) != null

    fun encodePublicKey(raw32: ByteArray): String {
        require(raw32.size == 32) { "Public key must be 32 bytes" }
        return encodeStrKey(VERSION_ACCOUNT_ID, raw32)
    }

    fun encodeSecretSeed(raw32: ByteArray): String {
        require(raw32.size == 32) { "Secret seed must be 32 bytes" }
        return encodeStrKey(VERSION_SEED, raw32)
    }

    private fun encodeStrKey(version: Byte, payload32: ByteArray): String {
        val body = ByteArray(1 + payload32.size + 2)
        body[0] = version
        System.arraycopy(payload32, 0, body, 1, payload32.size)
        val crc = crc16Xmodem(body, 0, 1 + payload32.size)
        body[1 + payload32.size] = (crc and 0xFF).toByte()
        body[2 + payload32.size] = ((crc ushr 8) and 0xFF).toByte()
        return base32Encode(body)
    }

    private fun decodeStrKey(encoded: String, expectedVersion: Byte): ByteArray? {
        if (encoded.length != 56) return null
        val decoded = base32Decode(encoded) ?: return null
        if (decoded.size != 35 || decoded[0] != expectedVersion) return null
        val expectedCrc = crc16Xmodem(decoded, 0, 33)
        val actualCrc = (decoded[33].toInt() and 0xFF) or ((decoded[34].toInt() and 0xFF) shl 8)
        if (expectedCrc != actualCrc) return null
        return decoded.copyOfRange(1, 33)
    }

    private fun crc16Xmodem(data: ByteArray, offset: Int, len: Int): Int {
        var crc = 0x0000
        for (i in offset until (offset + len)) {
            var code = (crc ushr 8) xor (data[i].toInt() and 0xFF)
            code = code xor (code ushr 4)
            crc = (crc shl 8) and 0xFFFF
            crc = crc xor code
            code = (code shl 5) and 0xFFFF
            crc = crc xor code
            code = (code shl 7) and 0xFFFF
            crc = crc xor code
        }
        return crc and 0xFFFF
    }

    private fun base32Encode(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size * 8 + 4) / 5)
        var buffer = 0
        var bitsLeft = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                out.append(BASE32_ALPHABET[(buffer ushr (bitsLeft - 5)) and 0x1F])
                bitsLeft -= 5
            }
        }
        if (bitsLeft > 0) {
            out.append(BASE32_ALPHABET[(buffer shl (5 - bitsLeft)) and 0x1F])
        }
        return out.toString()
    }

    private fun base32Decode(str: String): ByteArray? {
        val out = ArrayList<Byte>(str.length * 5 / 8)
        var buffer = 0
        var bitsLeft = 0
        for (ch in str.uppercase()) {
            val val5 = BASE32_ALPHABET.indexOf(ch)
            if (val5 < 0) return null
            buffer = (buffer shl 5) or val5
            bitsLeft += 5
            if (bitsLeft >= 8) {
                out.add(((buffer ushr (bitsLeft - 8)) and 0xFF).toByte())
                bitsLeft -= 8
            }
        }
        return out.toByteArray()
    }
}

/**
 * Early-stage Stellar Testnet client for USDC & XLM balance inspection, Friendbot faucet funding,
 * recent payments, and SEP-0007 `web+stellar:pay` drafts under [NetworkSafetyGuard].
 */
class StellarTestnetClient(
    private val horizonBaseUrl: String = TESTNET_HORIZON_URL,
    private val friendbotBaseUrl: String = TESTNET_FRIENDBOT_URL,
    private val usdcIssuer: String = TESTNET_USDC_ISSUER,
    private val allowLoopbackForTest: Boolean = false,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    suspend fun fundTestnetAccount(publicKey: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = publicKey.trim()
            require(StellarAddressCodec.isValidPublicKey(clean)) {
                "Dirección pública Stellar inválida (debe iniciar con G y tener 56 caracteres)."
            }
            val url = "${friendbotBaseUrl.trimEnd('/')}/?addr=$clean"
            NetworkSafetyGuard.validateUrl(
                rawUrl = url,
                allowHttp = allowLoopbackForTest,
                allowLoopback = allowLoopbackForTest,
            ).getOrThrow()

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "HandPilot-StellarTestnet/0.1")
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                check(resp.isSuccessful) {
                    if (resp.code == 400 && "already funded" in body.lowercase()) {
                        "Esta cuenta ya recibió XLM de prueba en Friendbot."
                    } else {
                        "Friendbot Testnet devolvió HTTP ${resp.code}"
                    }
                }
                "Cuenta fondeada con 10,000 XLM de prueba en Stellar Testnet."
            }
        }
    }

    suspend fun fetchAccountSnapshot(publicKey: String): Result<StellarAccountSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = publicKey.trim()
            require(StellarAddressCodec.isValidPublicKey(clean)) {
                "Dirección pública Stellar inválida."
            }
            val accountUrl = "${horizonBaseUrl.trimEnd('/')}/accounts/$clean"
            NetworkSafetyGuard.validateUrl(
                rawUrl = accountUrl,
                allowHttp = allowLoopbackForTest,
                allowLoopback = allowLoopbackForTest,
            ).getOrThrow()

            val accReq = Request.Builder().url(accountUrl).build()
            val (exists, xlm, usdc, hasTrustline, seq) = client.newCall(accReq).execute().use { resp ->
                if (resp.code == 404) {
                    return@use AccountParsed(false, "0.0000000", "0.0000000", false, "0")
                }
                val raw = resp.body?.string().orEmpty()
                check(resp.isSuccessful) { "Horizon Testnet HTTP ${resp.code}" }
                val root = json.parseToJsonElement(raw).jsonObject
                val sequence = root["sequence"]?.jsonPrimitive?.content.orEmpty().ifBlank { "0" }
                val balances = root["balances"]?.jsonArray.orEmpty()
                var xlmBal = "0.0000000"
                var usdcBal = "0.0000000"
                var trustline = false
                for (b in balances) {
                    val obj = b.jsonObject
                    val assetType = obj["asset_type"]?.jsonPrimitive?.content.orEmpty()
                    val code = obj["asset_code"]?.jsonPrimitive?.content.orEmpty()
                    val issuer = obj["asset_issuer"]?.jsonPrimitive?.content.orEmpty()
                    val bal = obj["balance"]?.jsonPrimitive?.content.orEmpty().ifBlank { "0.0000000" }
                    if (assetType == "native") {
                        xlmBal = bal
                    } else if (code.equals("USDC", ignoreCase = true) && (issuer == usdcIssuer || usdcIssuer.isBlank())) {
                        usdcBal = bal
                        trustline = true
                    }
                }
                AccountParsed(true, xlmBal, usdcBal, trustline, sequence)
            }

            if (!exists) {
                return@runCatching StellarAccountSnapshot(
                    publicKey = clean,
                    existsOnTestnet = false,
                )
            }

            val payments = fetchRecentPayments(clean)
            StellarAccountSnapshot(
                publicKey = clean,
                existsOnTestnet = true,
                xlmBalance = xlm,
                usdcBalance = usdc,
                hasUsdcTrustline = hasTrustline,
                sequence = seq,
                recentPayments = payments,
            )
        }
    }

    private fun fetchRecentPayments(publicKey: String): List<StellarPaymentRecord> = runCatching {
        val url = "${horizonBaseUrl.trimEnd('/')}/accounts/$publicKey/payments?limit=5&order=desc"
        NetworkSafetyGuard.validateUrl(
            rawUrl = url,
            allowHttp = allowLoopbackForTest,
            allowLoopback = allowLoopbackForTest,
        ).getOrThrow()
        val req = Request.Builder().url(url).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching emptyList()
            val raw = resp.body?.string().orEmpty()
            val root = json.parseToJsonElement(raw).jsonObject
            val records = root["_embedded"]?.jsonObject?.get("records")?.jsonArray ?: return@runCatching emptyList()
            records.mapNotNull { el ->
                val obj = el.jsonObject
                val type = obj["type"]?.jsonPrimitive?.content.orEmpty()
                val amount = obj["amount"]?.jsonPrimitive?.content
                    ?: obj["starting_balance"]?.jsonPrimitive?.content
                    ?: return@mapNotNull null
                val assetCode = if (obj["asset_type"]?.jsonPrimitive?.content == "native" || type == "create_account") {
                    "XLM"
                } else {
                    obj["asset_code"]?.jsonPrimitive?.content ?: "ASSET"
                }
                StellarPaymentRecord(
                    id = obj["id"]?.jsonPrimitive?.content.orEmpty(),
                    type = type,
                    amount = amount,
                    assetCode = assetCode,
                    from = obj["from"]?.jsonPrimitive?.content ?: obj["funder"]?.jsonPrimitive?.content.orEmpty(),
                    to = obj["to"]?.jsonPrimitive?.content ?: obj["account"]?.jsonPrimitive?.content.orEmpty(),
                    createdAt = obj["created_at"]?.jsonPrimitive?.content.orEmpty(),
                )
            }
        }
    }.getOrDefault(emptyList())

    fun buildSep7UsdcPayUri(
        destination: String,
        amountUsdc: Double,
        memo: String = "",
        maxAllowedUsdc: Double = 25.0,
    ): Result<String> = runCatching {
        val cleanDest = destination.trim()
        require(StellarAddressCodec.isValidPublicKey(cleanDest)) {
            "Dirección destino Stellar inválida (debe iniciar con G y pasar StrKey CRC-16)."
        }
        require(amountUsdc > 0.0 && amountUsdc.isFinite()) {
            "El monto en USDC debe ser mayor a 0."
        }
        require(amountUsdc <= maxAllowedUsdc) {
            "El monto ($amountUsdc USDC) supera tu límite de seguridad por operación ($maxAllowedUsdc USDC)."
        }
        val formattedAmt = String.format(java.util.Locale.US, "%.2f", amountUsdc)
        val base = StringBuilder("web+stellar:pay?destination=$cleanDest&amount=$formattedAmt&asset_code=USDC&asset_issuer=$usdcIssuer")
        val cleanMemo = memo.trim().take(28)
        if (cleanMemo.isNotEmpty()) {
            base.append("&memo=").append(URLEncoder.encode(cleanMemo, StandardCharsets.UTF_8.name()))
            base.append("&memo_type=MEMO_TEXT")
        }
        base.toString()
    }

    /**
     * Builds a Code Witness SEP-0007 payment URI using exact integer stroops and RFC 6962
     * Merkle Root anchored via `memo_type=MEMO_HASH`.
     */
    fun buildSep7WitnessPayUri(
        destination: String,
        amountStroops: Long,
        memoHashBase64: String,
    ): Result<String> = runCatching {
        val cleanDest = destination.trim()
        require(StellarAddressCodec.isValidPublicKey(cleanDest)) {
            "Dirección destino Stellar inválida."
        }
        require(amountStroops > 0L) { "El monto en stroops debe ser > 0." }
        val whole = amountStroops / CodeWitnessPaymentGate.STROOPS_PER_USDC
        val frac = amountStroops % CodeWitnessPaymentGate.STROOPS_PER_USDC
        val formattedExact = "$whole.${"%07d".format(frac)}".trimEnd('0').let {
            if (it.endsWith(".")) "${it}00" else it
        }
        val encodedHash = URLEncoder.encode(memoHashBase64.trim(), StandardCharsets.UTF_8.name())
        "web+stellar:pay?destination=$cleanDest&amount=$formattedExact&asset_code=USDC&asset_issuer=$usdcIssuer&memo=$encodedHash&memo_type=MEMO_HASH"
    }

    @Serializable
    data class HorizonMemoVerification(
        val txHash: String,
        val found: Boolean,
        val memoType: String = "",
        val onChainMemoHex: String = "",
        val matchesExpectedRoot: Boolean = false,
        val ledger: String = "",
        val createdAt: String = "",
    )

    /**
     * Independent Horizon Testnet auditor (mirrors `Code-Witness/scripts/auditor.ts`):
     * fetches `/transactions/{txHash}` and checks whether its on-chain `MEMO_HASH` matches
     * the expected RFC 6962 Merkle Root without trusting any local database.
     */
    suspend fun verifyMemoHashOnHorizon(
        txHash: String,
        expectedMerkleRootHex: String,
    ): Result<HorizonMemoVerification> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanHash = txHash.trim()
            require(Regex("^[0-9a-fA-F]{64}$").matches(cleanHash)) {
                "El hash de transacción Stellar debe tener 64 caracteres hexadecimales."
            }
            val url = "${horizonBaseUrl.trimEnd('/')}/transactions/$cleanHash"
            NetworkSafetyGuard.validateUrl(
                rawUrl = url,
                allowHttp = allowLoopbackForTest,
                allowLoopback = allowLoopbackForTest,
            ).getOrThrow()

            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 404) {
                    return@runCatching HorizonMemoVerification(txHash = cleanHash, found = false)
                }
                val raw = resp.body?.string().orEmpty()
                check(resp.isSuccessful) { "Horizon Testnet HTTP ${resp.code}" }
                val obj = json.parseToJsonElement(raw).jsonObject
                val memoType = obj["memo_type"]?.jsonPrimitive?.content.orEmpty()
                val memoRaw = obj["memo"]?.jsonPrimitive?.content.orEmpty()
                val onChainHex = if (memoType.equals("hash", ignoreCase = true) && memoRaw.isNotBlank()) {
                    runCatching {
                        val decoded = java.util.Base64.getDecoder().decode(memoRaw)
                        Rfc6962MerkleTree.toHex(decoded)
                    }.getOrDefault("")
                } else {
                    ""
                }
                val expectedClean = expectedMerkleRootHex.trim()
                val matches = expectedClean.isNotBlank() && onChainHex.equals(expectedClean, ignoreCase = true)
                HorizonMemoVerification(
                    txHash = cleanHash,
                    found = true,
                    memoType = memoType,
                    onChainMemoHex = onChainHex,
                    matchesExpectedRoot = matches,
                    ledger = obj["ledger"]?.jsonPrimitive?.content.orEmpty(),
                    createdAt = obj["created_at"]?.jsonPrimitive?.content.orEmpty(),
                )
            }
        }
    }

    /**
     * Reads public status of a Trustless Work Core API v2 multi-release escrow on Stellar Testnet.
     */
    suspend fun fetchTrustlessWorkEscrowStatus(
        contractId: String,
        apiKey: String = "",
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = contractId.trim()
            require(cleanId.startsWith("C") && cleanId.length >= 20) {
                "El contractId de Soroban/Trustless Work debe comenzar con 'C'."
            }
            val url = "$TRUSTLESS_WORK_TESTNET_API/escrow/multi-release/v2/$cleanId"
            NetworkSafetyGuard.validateUrl(
                rawUrl = url,
                allowHttp = allowLoopbackForTest,
                allowLoopback = allowLoopbackForTest,
            ).getOrThrow()
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", "HandPilot-CodeWitness/0.1")
            if (apiKey.isNotBlank()) {
                reqBuilder.header("x-api-key", apiKey.trim())
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                check(resp.isSuccessful) { "Trustless Work API HTTP ${resp.code}" }
                "Escrow $cleanId verificado (${raw.length} bytes recibidos de Trustless Work Testnet)."
            }
        }
    }

    private data class AccountParsed(
        val exists: Boolean,
        val xlm: String,
        val usdc: String,
        val hasUsdcTrustline: Boolean,
        val sequence: String,
    )

    companion object {
        const val TESTNET_HORIZON_URL = "https://horizon-testnet.stellar.org"
        const val TESTNET_FRIENDBOT_URL = "https://friendbot.stellar.org"
        const val TRUSTLESS_WORK_TESTNET_API = "https://beta.api.trustlesswork.com"
        // Official Circle USDC issuer on Stellar Testnet
        const val TESTNET_USDC_ISSUER = "GBBD47IF6LWK7P7MDEVSCWR7DPUWV3NY3DTQEVFL4NAT4AQH3ZLLFLA5"
    }
}

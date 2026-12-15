package com.mobilebot.ecosystem

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * HandPilot **Peaje Autónomo 402** — HTTP 402 Payment-Required Challenge Engine
 * hardened by ALL 6 Code Witness cryptographic gates (`G0–G5`) + RFC 6962 Merkle `MEMO_HASH`.
 *
 * Unlike plain x402 wallets that only enforce a daily cap, every HTTP 402 challenge in HandPilot
 * binds the requested API resource + invoice into a SHA-256 evidence digest (G3) and requires
 * signed SKILL.md (G0), exact integer stroops + 2/2 co-approval (G1), StrKey (G2), atomic lock (G4),
 * and Merkle root anchoring (G5).
 */
@Serializable
data class Toll402Challenge(
    val resourceUrl: String,
    val destinationPublicKey: String,
    val amountUsdc: Double,
    val invoiceId: String,
    val assetCode: String = "USDC",
    val network: String = "stellar-testnet",
)

object AutonomousToll402Engine {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Parses either a JSON HTTP 402 challenge payload or a `WWW-Authenticate` / `X-Payment-Required`
     * key=value header string into a strongly-typed [Toll402Challenge].
     */
    fun parseChallenge(rawPayload: String): Result<Toll402Challenge> = runCatching {
        val clean = rawPayload.trim()
        require(clean.isNotBlank()) { "El reto HTTP 402 está vacío." }
        if (clean.startsWith("{")) {
            val obj = json.parseToJsonElement(clean).jsonObject
            val resource = obj["resource"]?.jsonPrimitive?.content
                ?: obj["resourceUrl"]?.jsonPrimitive?.content.orEmpty()
            val dest = obj["destination"]?.jsonPrimitive?.content
                ?: obj["payTo"]?.jsonPrimitive?.content.orEmpty()
            val amt = obj["amount_usdc"]?.jsonPrimitive?.doubleOrNull
                ?: obj["amount"]?.jsonPrimitive?.content?.toDoubleOrNull()
                ?: 0.0
            val invoice = obj["invoice_id"]?.jsonPrimitive?.content
                ?: obj["invoiceId"]?.jsonPrimitive?.content
                ?: "inv_${System.currentTimeMillis()}"
            require(dest.isNotBlank() && amt > 0.0) { "Reto 402 JSON incompleto (requiere destination y amount_usdc > 0)." }
            Toll402Challenge(
                resourceUrl = resource.ifBlank { "https://api.example.com/402" },
                destinationPublicKey = dest.trim(),
                amountUsdc = amt,
                invoiceId = invoice.trim(),
            )
        } else {
            fun extractKv(key: String): String =
                Regex("""(?i)\b$key\s*=\s*"?([^",\s]+)"?""").find(clean)?.groupValues?.get(1).orEmpty()

            val dest = extractKv("destination").ifBlank { extractKv("payTo") }
            val amt = extractKv("amount_usdc").ifBlank { extractKv("amount") }.toDoubleOrNull() ?: 0.0
            val resource = extractKv("resource").ifBlank { "https://api.example.com/402" }
            val invoice = extractKv("invoice_id").ifBlank { extractKv("invoice") }.ifBlank { "inv_${System.currentTimeMillis()}" }
            require(dest.isNotBlank() && amt > 0.0) { "Header HTTP 402 inválido (falta destination o amount_usdc)." }
            Toll402Challenge(
                resourceUrl = resource,
                destinationPublicKey = dest,
                amountUsdc = amt,
                invoiceId = invoice,
            )
        }
    }

    /**
     * Evaluates an HTTP 402 challenge strictly through [CodeWitnessPaymentGate] (`G0–G5`).
     */
    fun evaluateChallenge(
        gate: CodeWitnessPaymentGate,
        policy: CodeWitnessPolicy,
        currentPolicyMarkdownOnDisk: String,
        senderPublicKey: String,
        challenge: Toll402Challenge,
        humanCoApproved: Boolean,
    ): CodeWitnessReceipt {
        val amountStroops = CodeWitnessPaymentGate.usdcToStroops(challenge.amountUsdc)
        val evidenceCanonical = "HTTP402|resource=${challenge.resourceUrl}|invoice=${challenge.invoiceId}|dest=${challenge.destinationPublicKey}|stroops=$amountStroops"
        val evidenceSha = Rfc6962MerkleTree.sha256Hex(evidenceCanonical)
        return gate.evaluate(
            policy = policy,
            currentPolicyMarkdownOnDisk = currentPolicyMarkdownOnDisk,
            proposal = CodeWitnessPaymentProposal(
                senderPublicKey = senderPublicKey,
                destinationPublicKey = challenge.destinationPublicKey,
                amountStroops = amountStroops,
                evidenceSummary = "Peaje 402 · ${challenge.invoiceId} (${challenge.resourceUrl.take(40)})",
                evidenceSha256 = evidenceSha,
                humanCoApproved = humanCoApproved,
                nonce = "toll402_${challenge.invoiceId}",
            ),
        )
    }

    fun buildSampleChallengeJson(destinationPublicKey: String): String =
        """{"resource":"https://api.datafeed.example/v1/market-report","destination":"$destinationPublicKey","amount_usdc":0.50,"invoice_id":"inv_402_${System.currentTimeMillis() % 10000}"}"""
}

package com.mobilebot.app.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.mobilebot.ecosystem.OAuthSecretStore
import com.mobilebot.security.SecurityHashes
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware/OS-backed Android Keystore (`AES/GCM/NoPadding`) secret vault encrypting
 * OAuth PKCE verifiers and access/refresh tokens at rest inside SharedPreferences.
 */
class AndroidKeystoreOAuthStore(context: Context) : OAuthSecretStore {
    private val prefs = context.applicationContext.getSharedPreferences("mobilebot_oauth_vault", Context.MODE_PRIVATE)
    private val keyAlias = "mobilebot_oauth_aes_key"

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    override fun saveSecret(key: String, value: String) {
        val encoded = encryptRaw(value) ?: return
        prefs.edit().putString(key, encoded).apply()
    }

    override fun readSecret(key: String): String? {
        val rawB64 = prefs.getString(key, null) ?: return null
        return decryptRaw(rawB64)
    }

    override fun deleteSecret(key: String) {
        prefs.edit().remove(key).apply()
    }

    fun encryptAtRest(plainText: String): String {
        if (plainText.isEmpty()) return plainText
        val enc = encryptRaw(plainText) ?: return plainText
        return "$ENC_PREFIX$enc"
    }

    fun decryptAtRest(storedText: String): String {
        if (!storedText.startsWith(ENC_PREFIX)) return storedText
        return decryptRaw(storedText.removePrefix(ENC_PREFIX)) ?: storedText
    }

    /**
     * Signs an audit entry SHA-256 hash with a device-bound HMAC key protected by AndroidKeyStore
     * AES-256-GCM so even full-table SQLite rewrites on disk are detected.
     */
    fun signAuditHash(entryHash: String): String {
        if (entryHash.isBlank()) return ""
        val keyBytes = getOrCreateAuditHmacKeyBytes()
        return SecurityHashes.hmacSha256Hex(keyBytes, entryHash)
    }

    private fun getOrCreateAuditHmacKeyBytes(): ByteArray {
        synchronized(this) {
            val existingHex = readSecret(AUDIT_HMAC_SECRET_KEY)
            if (existingHex != null && existingHex.length >= 64) {
                return runCatching {
                    existingHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                }.getOrNull() ?: ByteArray(0)
            }
            val fresh = ByteArray(32)
            SecureRandom().nextBytes(fresh)
            val hex = fresh.joinToString("") { "%02x".format(it) }
            saveSecret(AUDIT_HMAC_SECRET_KEY, hex)
            return fresh
        }
    }

    private fun encryptRaw(value: String): String? = runCatching {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + cipherText.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(cipherText, 0, combined, 1 + iv.size, cipherText.size)
        Base64.encodeToString(combined, Base64.NO_WRAP)
    }.getOrNull()

    private fun decryptRaw(rawB64: String): String? = runCatching {
        val combined = Base64.decode(rawB64, Base64.NO_WRAP)
        if (combined.size < 29) return null
        val ivLen = combined[0].toInt() and 0xFF
        if (ivLen !in 12..16 || combined.size <= 1 + ivLen + 16) return null
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val cipherText = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(cipherText), Charsets.UTF_8)
    }.getOrNull()

    companion object {
        private const val ENC_PREFIX = "enc_v1:"
        private const val AUDIT_HMAC_SECRET_KEY = "mobilebot_audit_hmac_secret_v1"
    }
}

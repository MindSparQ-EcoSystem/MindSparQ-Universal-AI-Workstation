package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore-backed AES-256-GCM vault for provider API keys and local AI server tokens.
 * Secrets are never logged or stored in plaintext in the SQLite database.
 */
class SecureKeyVault(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val isHardwareKeystoreReady: Boolean
        get() = runCatching { getOrCreateSecretKey() != null }.getOrDefault(false)

    fun saveSecret(aliasKey: String, plaintext: String) {
        if (plaintext.isBlank()) {
            deleteSecret(aliasKey)
            return
        }
        val secretKey = getOrCreateSecretKey()
            ?: throw IllegalStateException("Android Keystore key unavailable")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val payload = "${Base64.encodeToString(iv, Base64.NO_WRAP)}:${Base64.encodeToString(ciphertext, Base64.NO_WRAP)}"
        prefs.edit().putString(aliasKey, payload).apply()
    }

    fun readSecret(aliasKey: String): String? {
        val payload = prefs.getString(aliasKey, null) ?: return null
        val parts = payload.split(":")
        if (parts.size != 2) return null
        return runCatching {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val secretKey = getOrCreateSecretKey() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    fun hasSecret(aliasKey: String): Boolean = !readSecret(aliasKey).isNullOrBlank()

    fun deleteSecret(aliasKey: String) {
        prefs.edit().remove(aliasKey).apply()
    }

    fun getMaskedSecret(aliasKey: String): String {
        val raw = readSecret(aliasKey) ?: return "Not configured"
        return when {
            raw.length <= 8 -> "••••••••"
            else -> "${raw.take(4)}••••••••${raw.takeLast(4)}"
        }
    }

    fun getOrCreateServerToken(): String {
        val existing = readSecret(KEY_LOCAL_SERVER_TOKEN)
        if (!existing.isNullOrBlank()) return existing
        return rotateServerToken()
    }

    fun rotateServerToken(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        val token = "msq_" + Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        saveSecret(KEY_LOCAL_SERVER_TOKEN, token)
        return token
    }

    fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun verifyServerToken(providedToken: String?): Boolean {
        if (providedToken.isNullOrBlank()) return false
        val expected = readSecret(KEY_LOCAL_SERVER_TOKEN) ?: return false
        return MessageDigest.isEqual(
            sha256Hex(providedToken).toByteArray(Charsets.UTF_8),
            sha256Hex(expected).toByteArray(Charsets.UTF_8)
        )
    }

    private fun getOrCreateSecretKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val PREFS_NAME = "mindsparq_secure_vault"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "mindsparq_aes_master_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        const val KEY_OPENROUTER_API = "provider_key_openrouter"
        const val KEY_KIMI_API = "provider_key_kimi"
        const val KEY_CUSTOM_OPENAI_API = "provider_key_custom_openai"
        const val KEY_HUGGINGFACE_TOKEN = "provider_key_huggingface"
        const val KEY_LOCAL_SERVER_TOKEN = "local_server_bearer_token"
    }
}

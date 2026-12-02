package com.nabil.nexagnet.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface VaultCipher {
    fun encrypt(plaintext: ByteArray): ByteArray
    fun decrypt(payload: ByteArray): ByteArray
}

/**
 * Hardware-backed Android Keystore AES-256-GCM cipher.
 * Each encryption generates a fresh 12-byte random IV and appends a 128-bit GCM authentication tag.
 */
class AndroidKeystoreVaultCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : VaultCipher {

    override fun encrypt(plaintext: ByteArray): ByteArray {
        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv // 12 bytes for GCM
        val ciphertext = cipher.doFinal(plaintext)
        return ByteArray(1 + iv.size + ciphertext.size).apply {
            this[0] = iv.size.toByte()
            System.arraycopy(iv, 0, this, 1, iv.size)
            System.arraycopy(ciphertext, 0, this, 1 + iv.size, ciphertext.size)
        }
    }

    override fun decrypt(payload: ByteArray): ByteArray {
        require(payload.size > 14) { "Corrupted encrypted payload" }
        val ivLen = payload[0].toInt() and 0xFF
        require(ivLen in 12..16 && payload.size > 1 + ivLen) { "Invalid IV header" }
        val iv = payload.copyOfRange(1, 1 + ivLen)
        val ciphertext = payload.copyOfRange(1 + ivLen, payload.size)

        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(GCM_TAG_BITS, iv)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
        return cipher.doFinal(ciphertext)
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        const val DEFAULT_KEY_ALIAS = "nexagent_byok_gemini_aes256_key"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}

/**
 * Software AES-256-GCM VaultCipher for JVM unit tests where AndroidKeyStore provider is unavailable.
 */
class InMemoryAesGcmCipher(
    private val rawKeyBytes: ByteArray = ByteArray(32).apply { SecureRandom().nextBytes(this) }
) : VaultCipher {
    private val key = javax.crypto.spec.SecretKeySpec(rawKeyBytes, "AES")

    override fun encrypt(plaintext: ByteArray): ByteArray {
        val iv = ByteArray(12).apply { SecureRandom().nextBytes(this) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val ciphertext = cipher.doFinal(plaintext)
        return ByteArray(1 + iv.size + ciphertext.size).apply {
            this[0] = iv.size.toByte()
            System.arraycopy(iv, 0, this, 1, iv.size)
            System.arraycopy(ciphertext, 0, this, 1 + iv.size, ciphertext.size)
        }
    }

    override fun decrypt(payload: ByteArray): ByteArray {
        require(payload.size > 14) { "Corrupted encrypted payload" }
        val ivLen = payload[0].toInt() and 0xFF
        require(ivLen in 12..16 && payload.size > 1 + ivLen) { "Invalid IV header" }
        val iv = payload.copyOfRange(1, 1 + ivLen)
        val ciphertext = payload.copyOfRange(1 + ivLen, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }
}

/**
 * Encrypted private-storage vault for the user's BYOK Gemini API key.
 * - Never logs plaintext keys.
 * - Stores only AES-256-GCM ciphertext in app-private storage.
 * - Zeroizes intermediate byte buffers after encryption/decryption.
 */
class ApiKeyVault(
    private val storageFile: File,
    private val cipher: VaultCipher = AndroidKeystoreVaultCipher(),
    /** Optional key baked in at build time from .env (personal builds only). Ignored if blank/placeholder. */
    fallbackKey: String? = null
) {
    private val builtInKey: String? = fallbackKey?.trim()?.takeIf { it.length > 20 && !it.startsWith("MY_") }

    constructor(context: Context, fallbackKey: String? = null) : this(
        storageFile = File(context.filesDir, VAULT_FILE_NAME),
        cipher = AndroidKeystoreVaultCipher(),
        fallbackKey = fallbackKey
    )

    @Synchronized
    fun saveApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        require(trimmed.isNotEmpty()) { "API key cannot be blank" }
        val plainBytes = trimmed.toByteArray(StandardCharsets.UTF_8)
        try {
            val encrypted = cipher.encrypt(plainBytes)
            val encoded = Base64.getEncoder().encodeToString(encrypted)
            storageFile.parentFile?.mkdirs()
            storageFile.writeText(encoded, StandardCharsets.UTF_8)
        } finally {
            plainBytes.fill(0)
        }
    }

    @Synchronized
    fun readApiKey(): String? = readStoredKey() ?: builtInKey

    private fun readStoredKey(): String? {
        if (!storageFile.exists()) return null
        val encoded = storageFile.readText(StandardCharsets.UTF_8).trim()
        if (encoded.isEmpty()) return null
        val encrypted = runCatching { Base64.getDecoder().decode(encoded) }.getOrNull() ?: return null
        val plainBytes = try {
            cipher.decrypt(encrypted)
        } catch (_: Exception) {
            return null
        }
        return try {
            String(plainBytes, StandardCharsets.UTF_8)
        } finally {
            plainBytes.fill(0)
        }
    }

    @Synchronized
    fun hasApiKey(): Boolean {
        return readApiKey() != null
    }

    @Synchronized
    fun maskedKeyPreview(): String? {
        val key = readApiKey() ?: return null
        return if (key.length <= 8) {
            "••••••••"
        } else {
            "${key.take(4)}••••••••${key.takeLast(4)}"
        }
    }

    @Synchronized
    fun deleteApiKey(): Boolean {
        return if (storageFile.exists()) {
            // Overwrite before deleting
            runCatching {
                val len = storageFile.length().toInt().coerceIn(32, 4096)
                storageFile.writeBytes(ByteArray(len))
            }
            storageFile.delete()
        } else {
            true
        }
    }

    companion object {
        private const val VAULT_FILE_NAME = "nexagent_gemini_vault.enc"
    }
}

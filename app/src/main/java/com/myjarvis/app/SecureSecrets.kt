package com.myjarvis.app

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts API secrets with an AES-256 key held by Android Keystore.
 * The key material is non-exportable; only ciphertext is written to app preferences.
 */
object SecureSecrets {
    private const val STORE = "jarvis_secure_secrets"
    private const val KEY_ALIAS = "my_jarvis_api_secret_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    @Synchronized
    fun set(context: android.content.Context, name: String, value: String): Boolean {
        if (name !in setOf("gemini", "elevenlabs")) return false
        if (value.isEmpty()) return delete(context, name)
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            val encoded = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(encrypted, Base64.NO_WRAP)
            context.getSharedPreferences(STORE, android.content.Context.MODE_PRIVATE)
                .edit().putString(name, encoded).commit()
        } catch (_: Exception) { false }
    }

    @Synchronized
    fun get(context: android.content.Context, name: String): String? {
        if (name !in setOf("gemini", "elevenlabs")) return null
        return try {
            val stored = context.getSharedPreferences(STORE, android.content.Context.MODE_PRIVATE)
                .getString(name, null) ?: return null
            val parts = stored.split(":", limit = 2)
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) { null }
    }

    @Synchronized
    fun delete(context: android.content.Context, name: String): Boolean {
        if (name !in setOf("gemini", "elevenlabs")) return false
        return context.getSharedPreferences(STORE, android.content.Context.MODE_PRIVATE)
            .edit().remove(name).commit()
    }
}

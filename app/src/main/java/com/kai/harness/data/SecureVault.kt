package com.kai.harness.data

import android.content.Context
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

/**
 * Local-only encrypted storage. Values are encrypted with an AES-256-GCM key that
 * lives inside the Android Keystore (hardware backed where available).
 * Nothing is ever uploaded anywhere.
 */
class SecureVault(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("kai_vault", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val body = Base64.encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        "$iv:$body"
    }.getOrNull()

    private fun decrypt(payload: String): String? = runCatching {
        val parts = payload.split(":")
        if (parts.size != 2) return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(),
            GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP))
        )
        String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
    }.onFailure { Log.w(TAG, "decrypt failed: ${it.javaClass.simpleName}: ${it.message}") }.getOrNull()

    /**
     * Writes and immediately reads the value back, so a key that could not be
     * encrypted is reported instead of looking saved until the next app start.
     */
    fun putSecret(name: String, value: String): Boolean {
        val encrypted = encrypt(value) ?: return false
        // commit(), not apply(): the key must survive the app closing right after saving.
        val written = prefs.edit().putString(name, encrypted).commit()
        return written && getSecret(name) == value
    }

    fun getSecret(name: String): String? {
        val raw = prefs.getString(name, null) ?: return null
        return decrypt(raw)
    }

    fun remove(name: String) {
        prefs.edit().remove(name).apply()
    }

    fun putRaw(name: String, value: String) = prefs.edit().putString(name, value).apply()
    fun getRaw(name: String, default: String = ""): String = prefs.getString(name, default) ?: default

    fun putFlag(name: String, value: Boolean) = prefs.edit().putBoolean(name, value).apply()
    fun getFlag(name: String, default: Boolean = false): Boolean = prefs.getBoolean(name, default)

    private companion object {
        const val TAG = "KaiVault"
        const val ALIAS = "kai_harness_master_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

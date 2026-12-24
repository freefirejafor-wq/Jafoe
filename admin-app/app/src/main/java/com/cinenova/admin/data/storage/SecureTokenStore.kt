package com.cinenova.admin.data.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class StoredFirebaseSettings(
    val projectId: String = DEFAULT_PROJECT_ID,
    val databaseId: String = "(default)",
    val webApiKey: String = "",
    val telemetryUrl: String = ""
) {
    companion object {
        const val DEFAULT_PROJECT_ID = "cine-nova-14434"
    }
}

/**
 * Stores GitHub Admin Token and Firebase credentials encrypted via Android Keystore (AES-256-GCM).
 * Never hardcodes tokens in source or build configs.
 */
class SecureTokenStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveGitHubToken(token: String) {
        saveEncrypted(KEY_GITHUB_PAT, token.trim())
    }

    fun getGitHubToken(): String = readEncrypted(KEY_GITHUB_PAT)

    fun clearGitHubToken() {
        prefs.edit().remove(KEY_GITHUB_PAT).apply()
    }

    fun saveFirebaseSettings(settings: StoredFirebaseSettings) {
        prefs.edit()
            .putString(KEY_FB_PROJECT_ID, settings.projectId.trim().ifBlank { StoredFirebaseSettings.DEFAULT_PROJECT_ID })
            .putString(KEY_FB_DATABASE_ID, settings.databaseId.trim().ifBlank { "(default)" })
            .putString(KEY_FB_TELEMETRY_URL, settings.telemetryUrl.trim())
            .apply()
        if (settings.webApiKey.isBlank()) {
            prefs.edit().remove(KEY_FB_WEB_API_KEY).apply()
        } else {
            saveEncrypted(KEY_FB_WEB_API_KEY, settings.webApiKey.trim())
        }
    }

    fun getFirebaseSettings(): StoredFirebaseSettings = StoredFirebaseSettings(
        projectId = prefs.getString(KEY_FB_PROJECT_ID, StoredFirebaseSettings.DEFAULT_PROJECT_ID)
            ?.ifBlank { StoredFirebaseSettings.DEFAULT_PROJECT_ID } ?: StoredFirebaseSettings.DEFAULT_PROJECT_ID,
        databaseId = prefs.getString(KEY_FB_DATABASE_ID, "(default)")?.ifBlank { "(default)" } ?: "(default)",
        webApiKey = readEncrypted(KEY_FB_WEB_API_KEY),
        telemetryUrl = prefs.getString(KEY_FB_TELEMETRY_URL, "").orEmpty()
    )

    private fun saveEncrypted(key: String, plainText: String) {
        if (plainText.isBlank()) {
            prefs.edit().remove(key).apply()
            return
        }
        runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val combined = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
            prefs.edit().putString(key, combined).apply()
        }
    }

    private fun readEncrypted(key: String): String {
        val raw = prefs.getString(key, "").orEmpty()
        if (raw.isBlank() || !raw.contains(":")) return ""
        return runCatching {
            val (ivB64, dataB64) = raw.split(":", limit = 2)
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val data = Base64.decode(dataB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    companion object {
        private const val PREFS_NAME = "cinenova_admin_secure_prefs"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "cinenova_admin_aes_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_GITHUB_PAT = "github_pat_enc"
        private const val KEY_FB_PROJECT_ID = "fb_project_id"
        private const val KEY_FB_DATABASE_ID = "fb_database_id"
        private const val KEY_FB_WEB_API_KEY = "fb_web_api_key_enc"
        private const val KEY_FB_TELEMETRY_URL = "fb_telemetry_url"
    }
}

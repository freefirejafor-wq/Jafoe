package com.example.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest

/**
 * Lightweight local 4-digit PIN lock for the 18+ category tab.
 * Stores only a salted SHA-256 hash on disk so the raw PIN is never persisted in plain text.
 */
object AdultPinLock {
    private const val PREFS_NAME = "cinenova_security_prefs"
    private const val KEY_PIN_HASH = "adult_tab_pin_hash"
    private const val SALT = "cinenova_adult_lock_v1:"

    private val _isPinEnabledFlow = MutableStateFlow(false)
    val isPinEnabledFlow: StateFlow<Boolean> = _isPinEnabledFlow.asStateFlow()

    @Volatile
    private var initialized = false

    @Volatile
    private var unlockedInSession = false

    private fun ensureLoaded(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                val hash = context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .getString(KEY_PIN_HASH, null)
                _isPinEnabledFlow.value = !hash.isNullOrBlank()
                initialized = true
            }
        }
    }

    fun isPinSet(context: Context): Boolean {
        ensureLoaded(context)
        return _isPinEnabledFlow.value
    }

    fun isUnlockedThisSession(): Boolean = unlockedInSession

    fun markUnlockedThisSession() {
        unlockedInSession = true
    }

    fun setPin(context: Context, pin: String) {
        val clean = pin.trim()
        if (clean.length != 4 || !clean.all { it.isDigit() }) return
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PIN_HASH, sha256(SALT + clean))
            .apply()
        _isPinEnabledFlow.value = true
        unlockedInSession = false
        initialized = true
    }

    fun clearPin(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_PIN_HASH)
            .apply()
        _isPinEnabledFlow.value = false
        unlockedInSession = false
        initialized = true
    }

    fun verifyPin(context: Context, pin: String): Boolean {
        val clean = pin.trim()
        if (clean.length != 4 || !clean.all { it.isDigit() }) return false
        val savedHash = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PIN_HASH, null)
            ?.takeIf { it.isNotBlank() }
            ?: return false
        return MessageDigest.isEqual(
            savedHash.toByteArray(Charsets.UTF_8),
            sha256(SALT + clean).toByteArray(Charsets.UTF_8)
        )
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

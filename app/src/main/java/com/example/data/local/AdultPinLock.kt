package com.example.data.local

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Local 4-digit PIN lock for the 18+ category tab.
 * Stores a PBKDF2WithHmacSHA256 hash (10,000 iterations) with a per-device random 16-byte salt,
 * transparently upgrading legacy v1 SHA-256 hashes upon successful verification, and enforces
 * brute-force rate limiting (5 failed attempts -> 30-second cooldown).
 */
object AdultPinLock {
    private const val PREFS_NAME = "cinenova_security_prefs"
    private const val KEY_PIN_HASH = "adult_tab_pin_hash"
    private const val KEY_PIN_SALT = "adult_tab_pin_salt_v2"
    private const val KEY_FAILED_ATTEMPTS = "adult_tab_pin_failed_attempts"
    private const val KEY_LOCKOUT_UNTIL_MS = "adult_tab_pin_lockout_until_ms"

    private const val LEGACY_SALT = "cinenova_adult_lock_v1:"
    private const val V2_PREFIX = "pbkdf2_v2:"
    private const val PBKDF2_ITERATIONS = 10_000
    private const val PBKDF2_KEY_BITS = 256
    private const val MAX_FAILED_ATTEMPTS = 5
    private const val LOCKOUT_DURATION_MS = 30_000L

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

    fun lock() {
        unlockedInSession = false
    }

    fun getLockoutRemainingMs(context: Context): Long {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val until = prefs.getLong(KEY_LOCKOUT_UNTIL_MS, 0L)
        val remaining = until - System.currentTimeMillis()
        return if (remaining > 0L) remaining else 0L
    }

    fun getLockoutRemainingSeconds(context: Context): Int {
        val ms = getLockoutRemainingMs(context)
        return if (ms <= 0L) 0 else ((ms + 999L) / 1000L).toInt()
    }

    fun setPin(context: Context, pin: String) {
        val clean = pin.trim()
        if (clean.length != 4 || !clean.all { it.isDigit() }) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val salt = getOrCreateDeviceSalt(prefs)
        val encodedHash = V2_PREFIX + pbkdf2(clean, salt)
        prefs.edit()
            .putString(KEY_PIN_HASH, encodedHash)
            .remove(KEY_FAILED_ATTEMPTS)
            .remove(KEY_LOCKOUT_UNTIL_MS)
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
            .remove(KEY_FAILED_ATTEMPTS)
            .remove(KEY_LOCKOUT_UNTIL_MS)
            .apply()
        _isPinEnabledFlow.value = false
        unlockedInSession = false
        initialized = true
    }

    fun verifyPin(context: Context, pin: String): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL_MS, 0L)
        if (now < lockoutUntil) {
            return false
        }

        val clean = pin.trim()
        if (clean.length != 4 || !clean.all { it.isDigit() }) {
            recordFailedAttempt(prefs, now)
            return false
        }
        val savedHash = prefs.getString(KEY_PIN_HASH, null)
            ?.takeIf { it.isNotBlank() }
            ?: return false

        val matched = if (savedHash.startsWith(V2_PREFIX)) {
            val salt = getExistingDeviceSalt(prefs) ?: return false
            val expected = V2_PREFIX + pbkdf2(clean, salt)
            MessageDigest.isEqual(
                savedHash.toByteArray(Charsets.UTF_8),
                expected.toByteArray(Charsets.UTF_8)
            )
        } else {
            val legacyMatch = MessageDigest.isEqual(
                savedHash.toByteArray(Charsets.UTF_8),
                sha256(LEGACY_SALT + clean).toByteArray(Charsets.UTF_8)
            )
            if (legacyMatch) {
                // Transparently upgrade legacy SHA-256 hash to PBKDF2WithHmacSHA256
                val salt = getOrCreateDeviceSalt(prefs)
                val upgraded = V2_PREFIX + pbkdf2(clean, salt)
                prefs.edit().putString(KEY_PIN_HASH, upgraded).apply()
            }
            legacyMatch
        }

        if (matched) {
            prefs.edit()
                .remove(KEY_FAILED_ATTEMPTS)
                .remove(KEY_LOCKOUT_UNTIL_MS)
                .apply()
            return true
        }
        recordFailedAttempt(prefs, now)
        return false
    }

    private fun recordFailedAttempt(prefs: android.content.SharedPreferences, nowMs: Long) {
        val attempts = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
        val editor = prefs.edit()
        if (attempts >= MAX_FAILED_ATTEMPTS) {
            editor.putInt(KEY_FAILED_ATTEMPTS, 0)
            editor.putLong(KEY_LOCKOUT_UNTIL_MS, nowMs + LOCKOUT_DURATION_MS)
        } else {
            editor.putInt(KEY_FAILED_ATTEMPTS, attempts)
        }
        editor.apply()
    }

    private fun getExistingDeviceSalt(prefs: android.content.SharedPreferences): ByteArray? {
        val b64 = prefs.getString(KEY_PIN_SALT, null) ?: return null
        return runCatching { Base64.decode(b64, Base64.NO_WRAP) }
            .getOrNull()
            ?.takeIf { it.size >= 16 }
    }

    private fun getOrCreateDeviceSalt(prefs: android.content.SharedPreferences): ByteArray {
        getExistingDeviceSalt(prefs)?.let { return it }
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        prefs.edit().putString(KEY_PIN_SALT, Base64.encodeToString(bytes, Base64.NO_WRAP)).apply()
        return bytes
    }

    private fun pbkdf2(pin: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS)
        return try {
            val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val hash = skf.generateSecret(spec).encoded
            hash.joinToString("") { "%02x".format(it) }
        } finally {
            spec.clearPassword()
        }
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

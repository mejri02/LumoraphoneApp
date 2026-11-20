package com.lumora.player

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Adult-PIN storage. The PIN is never kept in clear text: only `pin1:<salt>:<hash>` is stored
 * (PBKDF2-HMAC-SHA256). A 4-digit PIN has only 10 000 combinations, so hashing alone cannot stop
 * someone who copies the file; the on-device brute-force lockout in AppVM.tryPin does the real
 * work, and the hash keeps the PIN from being read straight out of the preferences or a backup.
 * Old clear-text PINs (4 digits) still verify and are upgraded on the next start.
 */
object Pin {
    private const val PREFIX = "pin1:"
    private const val ITERATIONS = 20_000

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun unhex(s: String): ByteArray? {
        if (s.length % 2 != 0) return null
        return try {
            ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        } catch (_: NumberFormatException) {
            null
        }
    }

    private fun derive(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)).encoded

    /** Returns the stored form of [pin]; an empty PIN means "no PIN" and stays empty. */
    fun hash(pin: String): String {
        if (pin.isEmpty()) return ""
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return PREFIX + hex(salt) + ":" + hex(derive(pin, salt))
    }

    fun isHashed(stored: String) = stored.startsWith(PREFIX)

    /** True when [stored] is a valid stored PIN (hashed form or a legacy 4-digit PIN). */
    fun isValidStored(stored: String): Boolean {
        if (stored.isEmpty()) return true
        if (!isHashed(stored)) return stored.length == 4 && stored.all { it.isDigit() }
        val p = stored.removePrefix(PREFIX).split(':')
        if (p.size != 2) return false
        val salt = unhex(p[0]) ?: return false
        val hash = unhex(p[1]) ?: return false
        return salt.size == 16 && hash.size == 32
    }

    fun verify(entered: String, stored: String): Boolean {
        if (stored.isEmpty()) return true
        if (!isHashed(stored)) return MessageDigest.isEqual(entered.toByteArray(), stored.toByteArray())
        val p = stored.removePrefix(PREFIX).split(':')
        if (p.size != 2) return false
        val salt = unhex(p[0]) ?: return false
        val want = unhex(p[1]) ?: return false
        if (salt.size != 16 || want.size != 32) return false
        return try {
            MessageDigest.isEqual(derive(entered, salt), want)
        } catch (_: Exception) {
            false
        }
    }

    /** Seconds to wait after [fails] wrong attempts in a row (0 for the first four). */
    fun lockSeconds(fails: Int): Long = when {
        fails < 5 -> 0L
        else -> (30L shl (fails - 5).coerceAtMost(7)).coerceAtMost(3600L)
    }
}

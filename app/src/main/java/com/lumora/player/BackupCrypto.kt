package com.lumora.player

import java.io.IOException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Optional password protection for backup files (PBKDF2-HMAC-SHA256 + AES-256-GCM).
 * Format (text, one value per line): `lumora-enc1`, iterations, salt, iv, ciphertext (all hex).
 */
object BackupCrypto {
    private const val MAGIC = "lumora-enc1"
    private const val ITERATIONS = 120_000

    fun isEncrypted(text: String) = text.trimStart().startsWith(MAGIC)

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun unhex(s: String): ByteArray =
        try {
            if (s.length % 2 != 0) throw NumberFormatException()
            ByteArray(s.length / 2) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        } catch (_: NumberFormatException) {
            throw IOException("The backup file is damaged")
        }

    private fun key(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256)).encoded
        return SecretKeySpec(raw, "AES")
    }

    fun encrypt(plain: String, password: String): String {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password, salt, ITERATIONS), GCMParameterSpec(128, iv))
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        return listOf(MAGIC, ITERATIONS.toString(), hex(salt), hex(iv), hex(ct)).joinToString("\n")
    }

    fun decrypt(text: String, password: String): String {
        val lines = text.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size != 5 || lines[0] != MAGIC) throw IOException("The backup file is damaged")
        val iterations = lines[1].toIntOrNull()?.takeIf { it in 1_000..2_000_000 } ?: throw IOException("The backup file is damaged")
        val salt = unhex(lines[2])
        val iv = unhex(lines[3])
        val ct = unhex(lines[4])
        if (salt.size != 16 || iv.size != 12 || ct.size < 16) {
            throw IOException("The backup file is damaged")
        }
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
            String(c.doFinal(ct), Charsets.UTF_8)
        } catch (_: Exception) {
            throw IOException("Wrong password")
        }
    }
}

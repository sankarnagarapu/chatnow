package org.sankar.chatnow.auth

import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator
import java.security.Key
import java.security.SecureRandom
import java.time.Instant
import javax.crypto.spec.SecretKeySpec

/**
 * TOTP (RFC 6238) service using the java-otp library.
 * Secrets are stored and transmitted as Base32 strings (compatible with all authenticator apps).
 * Uses an inline Base32 decoder — no Apache Commons required.
 */
object TotpService {
    private val generator = TimeBasedOneTimePasswordGenerator()
    private val random = SecureRandom()
    private val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /** Generate a new random 160-bit Base32-encoded TOTP secret. */
    fun generateSecret(): String {
        val bytes = ByteArray(20) // 160 bits — standard TOTP secret size
        random.nextBytes(bytes)
        return encodeBase32(bytes)
    }

    /** Encode raw bytes to Base32 string (no padding). */
    private fun encodeBase32(data: ByteArray): String {
        val sb = StringBuilder()
        var buffer = 0
        var bitsLeft = 0
        for (b in data) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                bitsLeft -= 5
                sb.append(BASE32_ALPHABET[(buffer shr bitsLeft) and 0x1F])
            }
        }
        if (bitsLeft > 0) sb.append(BASE32_ALPHABET[(buffer shl (5 - bitsLeft)) and 0x1F])
        return sb.toString()
    }

    /** Decode a Base32 string (case-insensitive, padding optional) to raw bytes. */
    private fun decodeBase32(input: String): ByteArray {
        val cleaned = input.uppercase().trimEnd('=')
        var buffer = 0L
        var bitsLeft = 0
        val result = mutableListOf<Byte>()
        for (char in cleaned) {
            val value = BASE32_ALPHABET.indexOf(char)
            if (value < 0) continue
            buffer = (buffer shl 5) or value.toLong()
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                result.add(((buffer shr bitsLeft) and 0xFF).toByte())
            }
        }
        return result.toByteArray()
    }

    /** Decode a Base32 secret string into a [Key] usable by java-otp. */
    private fun secretToKey(base32Secret: String): Key {
        val bytes = decodeBase32(base32Secret)
        return SecretKeySpec(bytes, generator.algorithm)
    }

    /**
     * Generate the current TOTP code for a given secret.
     * Returned as a zero-padded 6-digit string.
     */
    fun generateCode(base32Secret: String): String {
        val key = secretToKey(base32Secret)
        val code = generator.generateOneTimePassword(key, Instant.now())
        return code.toString().padStart(6, '0')
    }

    /**
     * Verify a TOTP code with a ±[tolerance] window (default = 1 step = ±30 seconds).
     * Allows for minor clock drift between client and server.
     */
    fun verify(base32Secret: String, code: String, tolerance: Int = 1): Boolean {
        val key = secretToKey(base32Secret)
        val now = Instant.now()
        val step = generator.timeStep
        for (i in -tolerance..tolerance) {
            val windowTime = now.plusSeconds(step.toSeconds() * i)
            val expected = generator.generateOneTimePassword(key, windowTime)
                .toString().padStart(6, '0')
            if (expected == code) return true
        }
        return false
    }
}

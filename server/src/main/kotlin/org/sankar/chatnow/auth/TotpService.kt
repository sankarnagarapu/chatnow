package org.sankar.chatnow.auth

import java.security.SecureRandom

/**
 * Server-side TOTP operations.
 * Code generation and verification delegate to the shared [Totp] implementation
 * in the `core` module, guaranteeing algorithmic consistency with clients.
 */
object TotpService {
    private val random = SecureRandom()

    /** Generate a new random 160-bit Base32-encoded TOTP secret. */
    fun generateSecret(): String {
        val bytes = ByteArray(20) // 160 bits — standard TOTP secret size
        random.nextBytes(bytes)
        return Totp.encodeBase32(bytes)
    }

    /**
     * Generate the current TOTP code for a given Base32 secret.
     * Uses the current system time.
     */
    fun generateCode(base32Secret: String): String =
        Totp.generate(base32Secret, System.currentTimeMillis() / 1000L)

    /**
     * Verify a TOTP code with a ±[tolerance] window (default = 1 step = ±30 seconds).
     * Allows for minor clock drift between client and server.
     */
    fun verify(base32Secret: String, code: String, tolerance: Int = 1): Boolean =
        Totp.verify(base32Secret, code, tolerance, System.currentTimeMillis() / 1000L)
}

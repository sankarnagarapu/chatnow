package org.sankar.chatnow.auth

import kotlinx.datetime.Clock

/**
 * On-device TOTP code generator (RFC 6238).
 *
 * Delegates all cryptographic operations to [Totp] in the `core` module,
 * guaranteeing algorithmic consistency with the server.
 */
object TotpGenerator {
    /**
     * Generate the current 6-digit TOTP code for [base32Secret].
     * Uses the current system time with a 30-second time step.
     */
    fun generate(base32Secret: String): String =
        Totp.generate(base32Secret, Clock.System.now().epochSeconds)
}

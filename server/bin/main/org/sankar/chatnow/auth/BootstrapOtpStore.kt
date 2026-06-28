package org.sankar.chatnow.auth

import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.minutes

/**
 * Temporary storage for Telegram bootstrap OTPs (used only during registration and recovery).
 * Each entry expires after [OTP_TTL_MINUTES] and is rate-limited to [MAX_ATTEMPTS] guesses.
 */
internal data class OtpEntry(
    val otp: String,
    val expiresAt: Instant,
    var attempts: Int = 0,
)

private val OTP_TTL_MINUTES = 5.minutes
private const val MAX_ATTEMPTS = 5

object BootstrapOtpStore {
    private val store = ConcurrentHashMap<String, OtpEntry>()

    /** Store a new OTP for [phoneNumber], replacing any existing one. */
    fun put(phoneNumber: String, otp: String) {
        store[phoneNumber] = OtpEntry(
            otp = otp,
            expiresAt = Clock.System.now() + OTP_TTL_MINUTES,
        )
    }

    /**
     * Verify [otp] for [phoneNumber].
     * Returns `true` only if the OTP matches, hasn't expired, and hasn't exceeded max attempts.
     * A failed attempt always increments the counter. A successful one invalidates the entry.
     */
    fun verify(phoneNumber: String, otp: String): VerifyResult {
        val entry = store[phoneNumber] ?: return VerifyResult.NotFound

        if (Clock.System.now() > entry.expiresAt) {
            store.remove(phoneNumber)
            return VerifyResult.Expired
        }

        if (entry.attempts >= MAX_ATTEMPTS) {
            store.remove(phoneNumber)
            return VerifyResult.TooManyAttempts
        }

        entry.attempts++

        return if (entry.otp == otp) {
            store.remove(phoneNumber)
            VerifyResult.Valid
        } else {
            VerifyResult.Invalid
        }
    }

    fun invalidate(phoneNumber: String) {
        store.remove(phoneNumber)
    }

    enum class VerifyResult { Valid, Invalid, Expired, TooManyAttempts, NotFound }
}

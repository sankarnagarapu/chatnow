package org.sankar.chatnow.auth

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ─── Requests ─────────────────────────────────────────────────────────────────

@Serializable
data class RegisterRequest(
    @SerialName("phoneNumber") val phoneNumber: String,
)

@Serializable
data class RecoverRequest(
    @SerialName("phoneNumber") val phoneNumber: String,
)

@Serializable
data class LoginRequest(
    @SerialName("phoneNumber") val phoneNumber: String,
    @SerialName("otp") val otp: String,
)

@Serializable
data class RefreshRequest(
    @SerialName("refreshToken") val refreshToken: String,
)

// ─── Responses ────────────────────────────────────────────────────────────────

/**
 * Returned on successful authentication.
 * [totpSecret] is only present on first registration or device recovery.
 * The client must store it securely and then discard it from memory.
 */
@Serializable
data class AuthResponse(
    @SerialName("accessToken") val accessToken: String,
    @SerialName("refreshToken") val refreshToken: String,
    @SerialName("expiresIn") val expiresIn: Long,
    @SerialName("totpSecret") val totpSecret: String? = null,
)

@Serializable
data class ErrorResponse(
    @SerialName("error") val error: String,
    @SerialName("message") val message: String,
)

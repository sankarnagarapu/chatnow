package org.sankar.chatnow.auth

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import java.time.LocalDateTime
import java.util.Date
import java.util.UUID

private const val ACCESS_TOKEN_VALIDITY_SECONDS = 15 * 60L       // 15 minutes
private const val REFRESH_TOKEN_VALIDITY_SECONDS = 30 * 24 * 3600L // 30 days
private const val CLAIM_PHONE = "phone"
private const val CLAIM_TYPE = "type"

/**
 * JWT service using HMAC-SHA256 (HS256) with refresh token rotation.
 *
 * On each [generateTokens] call, the refresh token's JTI (JWT ID) is
 * persisted in the database. On token refresh, the old JTI is consumed
 * (one-time use) — a stolen refresh token can only be used once.
 */
class JwtService(
    secret: String,
    private val refreshTokenStore: RefreshTokenStore = RefreshTokenStore.Default,
) {
    init {
        require(secret.length >= 32) { "JWT_SECRET must be at least 32 characters" }
    }

    private val signerKey = secret.toByteArray()

    private fun createToken(phoneNumber: String, type: String, validitySeconds: Long): Pair<String, String> {
        val now = Date()
        val expiry = Date(now.time + validitySeconds * 1000)
        val jti = UUID.randomUUID().toString()
        val claims = JWTClaimsSet.Builder()
            .jwtID(jti)
            .issueTime(now)
            .expirationTime(expiry)
            .claim(CLAIM_PHONE, phoneNumber)
            .claim(CLAIM_TYPE, type)
            .build()
        val jwt = SignedJWT(JWSHeader(JWSAlgorithm.HS256), claims)
        jwt.sign(MACSigner(signerKey))
        return jwt.serialize() to jti
    }

    /**
     * Generate a new access + refresh token pair.
     * The refresh token's JTI is persisted for rotation (single-use).
     */
    fun generateTokens(phoneNumber: String, totpSecret: String? = null): AuthResponse {
        val (accessToken, _) = createToken(phoneNumber, "access", ACCESS_TOKEN_VALIDITY_SECONDS)
        val (refreshToken, refreshJti) = createToken(phoneNumber, "refresh", REFRESH_TOKEN_VALIDITY_SECONDS)

        // Persist the refresh token JTI for rotation
        val expiresAt = LocalDateTime.now().plusSeconds(REFRESH_TOKEN_VALIDITY_SECONDS)
        refreshTokenStore.consume(refreshJti, phoneNumber, expiresAt)

        return AuthResponse(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresIn = ACCESS_TOKEN_VALIDITY_SECONDS,
            totpSecret = totpSecret,
        )
    }

    /**
     * Extract the JTI from a raw JWT string without validating the signature.
     * Used by [AuthRoutes] to look up the refresh token in the DB before consuming it.
     */
    fun extractJti(token: String): String? {
        return try {
            SignedJWT.parse(token).jwtClaimsSet.jwtid
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Validate a token and return the phone number if valid, null otherwise.
     * [expectedType] is "access" or "refresh".
     */
    fun validate(token: String, expectedType: String): String? {
        return try {
            val jwt = SignedJWT.parse(token)
            if (!jwt.verify(MACVerifier(signerKey))) return null
            val claims = jwt.jwtClaimsSet
            if (claims.expirationTime.before(Date())) return null
            if (claims.getStringClaim(CLAIM_TYPE) != expectedType) return null
            claims.getStringClaim(CLAIM_PHONE)
        } catch (_: Exception) {
            null
        }
    }

    fun validateAccessToken(token: String): String? = validate(token, "access")
    fun validateRefreshToken(token: String): String? = validate(token, "refresh")
}

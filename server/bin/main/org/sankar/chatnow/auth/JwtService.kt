package org.sankar.chatnow.auth

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.MACSigner
import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import org.sankar.chatnow.auth.AuthResponse
import java.util.Date
import java.util.UUID

private const val ACCESS_TOKEN_VALIDITY_SECONDS = 15 * 60L       // 15 minutes
private const val REFRESH_TOKEN_VALIDITY_SECONDS = 30 * 24 * 3600L // 30 days
private const val CLAIM_PHONE = "phone"
private const val CLAIM_TYPE = "type"

/**
 * Stateless JWT service using HMAC-SHA256 (HS256).
 * [secret] must be at least 32 characters and loaded from environment variable JWT_SECRET.
 */
class JwtService(secret: String) {
    init {
        require(secret.length >= 32) { "JWT_SECRET must be at least 32 characters" }
    }

    private val signerKey = secret.toByteArray()

    private fun createToken(phoneNumber: String, type: String, validitySeconds: Long): String {
        val now = Date()
        val expiry = Date(now.time + validitySeconds * 1000)
        val claims = JWTClaimsSet.Builder()
            .jwtID(UUID.randomUUID().toString())
            .issueTime(now)
            .expirationTime(expiry)
            .claim(CLAIM_PHONE, phoneNumber)
            .claim(CLAIM_TYPE, type)
            .build()
        val jwt = SignedJWT(JWSHeader(JWSAlgorithm.HS256), claims)
        jwt.sign(MACSigner(signerKey))
        return jwt.serialize()
    }

    fun generateTokens(phoneNumber: String, totpSecret: String? = null): AuthResponse {
        return AuthResponse(
            accessToken = createToken(phoneNumber, "access", ACCESS_TOKEN_VALIDITY_SECONDS),
            refreshToken = createToken(phoneNumber, "refresh", REFRESH_TOKEN_VALIDITY_SECONDS),
            expiresIn = ACCESS_TOKEN_VALIDITY_SECONDS,
            totpSecret = totpSecret,
        )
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
        } catch (e: Exception) {
            null
        }
    }

    fun validateAccessToken(token: String): String? = validate(token, "access")
    fun validateRefreshToken(token: String): String? = validate(token, "refresh")
}

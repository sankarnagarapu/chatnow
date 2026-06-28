package org.sankar.chatnow.auth

import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

/** Basic E.164 phone validation: starts with +, 8–15 digits total. */
private fun isValidPhone(phone: String): Boolean =
    phone.matches(Regex("""^\+[1-9]\d{7,14}$"""))

/** TOTP login rate limiter: 5 attempts per phone per 5 minutes. */
private val loginRateLimiter = RateLimiter(maxAttempts = 5, windowSeconds = 300)

/** Registration/recovery rate limiter: 3 attempts per phone per 10 minutes. */
private val registerRateLimiter = RateLimiter(maxAttempts = 3, windowSeconds = 600)

fun Route.authRoutes(jwtService: JwtService) {

    /**
     * POST /auth/register
     * Creates a new user, generates a TOTP secret and JWT tokens, returns them immediately.
     */
    post("/auth/register") {
        val body = runCatching { call.receive<RegisterRequest>() }.getOrNull()
            ?: return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("invalid_body", "Request body is required")
            )

        if (!isValidPhone(body.phoneNumber)) {
            return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("invalid_phone", "Phone number must be in E.164 format (e.g. +919876543210)")
            )
        }

        if (!registerRateLimiter.tryAcquire(body.phoneNumber)) {
            return@post call.respond(
                HttpStatusCode.TooManyRequests,
                ErrorResponse("rate_limited", "Too many registration attempts. Try again later.")
            )
        }

        if (UserStore.exists(body.phoneNumber)) {
            return@post call.respond(
                HttpStatusCode.Conflict,
                ErrorResponse("already_registered", "This phone number is already registered. Use /auth/recover to regain access.")
            )
        }

        val totpSecret = TotpService.generateSecret()
        UserStore.register(body.phoneNumber, totpSecret)

        val response = jwtService.generateTokens(body.phoneNumber, totpSecret = totpSecret)
        call.respond(HttpStatusCode.OK, response)
    }

    /**
     * POST /auth/recover
     * Existing user on a new device. Rotates the TOTP secret, invalidates all
     * existing refresh tokens, and returns new tokens.
     */
    post("/auth/recover") {
        val body = runCatching { call.receive<RecoverRequest>() }.getOrNull()
            ?: return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("invalid_body", "Request body is required")
            )

        val user = UserStore.findByPhone(body.phoneNumber)
            ?: return@post call.respond(
                HttpStatusCode.NotFound,
                ErrorResponse("not_registered", "No account found for this phone number. Use /auth/register.")
            )

        if (!registerRateLimiter.tryAcquire("recover:${body.phoneNumber}")) {
            return@post call.respond(
                HttpStatusCode.TooManyRequests,
                ErrorResponse("rate_limited", "Too many recovery attempts. Try again later.")
            )
        }

        val newSecret = TotpService.generateSecret()
        UserStore.rotateSecret(body.phoneNumber, newSecret)
        // Invalidate all existing refresh tokens — the old device can no longer refresh
        RefreshTokenStore.invalidateAll(body.phoneNumber)

        val response = jwtService.generateTokens(body.phoneNumber, totpSecret = newSecret)
        call.respond(HttpStatusCode.OK, response)
    }

    /**
     * POST /auth/login
     * Silent login using the on-device TOTP.
     * The client computes the 6-digit code from the stored secret and sends it here.
     */
    post("/auth/login") {
        val body = runCatching { call.receive<LoginRequest>() }.getOrNull()
            ?: return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("invalid_body", "Request body is required")
            )

        val user = UserStore.findByPhone(body.phoneNumber)
            ?: return@post call.respond(
                HttpStatusCode.NotFound,
                ErrorResponse("not_registered", "Phone number not found.")
            )

        if (!loginRateLimiter.tryAcquire(body.phoneNumber)) {
            return@post call.respond(
                HttpStatusCode.TooManyRequests,
                ErrorResponse("rate_limited", "Too many login attempts. Try again later.")
            )
        }

        if (!TotpService.verify(user.totpSecret, body.otp)) {
            return@post call.respond(
                HttpStatusCode.Unauthorized,
                ErrorResponse("invalid_totp", "Invalid or expired TOTP code.")
            )
        }

        // Reset rate limiter on successful login
        loginRateLimiter.reset(body.phoneNumber)
        call.respond(HttpStatusCode.OK, jwtService.generateTokens(body.phoneNumber))
    }

    /**
     * POST /auth/refresh
     * Exchange a valid refresh token for a new access + refresh token pair.
     *
     * Uses refresh token rotation: the old refresh token's JTI is consumed
     * (one-time use) before issuing a new pair. If the old JTI was already
     * consumed (replay attack), all refresh tokens for the user are invalidated
     * as a precaution.
     */
    post("/auth/refresh") {
        val body = runCatching { call.receive<RefreshRequest>() }.getOrNull()
            ?: return@post call.respond(
                HttpStatusCode.BadRequest,
                ErrorResponse("invalid_body", "Request body is required")
            )

        val phone = jwtService.validateRefreshToken(body.refreshToken)
            ?: return@post call.respond(
                HttpStatusCode.Unauthorized,
                ErrorResponse("invalid_token", "Refresh token is invalid or expired.")
            )

        val jti = jwtService.extractJti(body.refreshToken) ?: return@post call.respond(
            HttpStatusCode.Unauthorized,
            ErrorResponse("invalid_token", "Could not extract token ID.")
        )

        // Consume the old refresh token JTI (single-use)
        if (!RefreshTokenStore.consume(jti)) {
            // JTI was already consumed — possible replay attack.
            // Invalidate all refresh tokens for this user as a precaution.
            RefreshTokenStore.invalidateAll(phone)
            return@post call.respond(
                HttpStatusCode.Unauthorized,
                ErrorResponse("token_reused", "Refresh token has already been used. All sessions have been invalidated.")
            )
        }

        val response = jwtService.generateTokens(phone)
        call.respond(HttpStatusCode.OK, response)
    }
}

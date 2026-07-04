package org.sankar.chatnow.auth

import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Route.authRoutes(authService: AuthService) {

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

        val result = authService.register(body.phoneNumber)
        if (result.response != null) {
            call.respond(HttpStatusCode.OK, result.response)
        } else {
            call.respond(result.httpStatus, result.error!!)
        }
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

        val result = authService.recover(body.phoneNumber)
        if (result.response != null) {
            call.respond(HttpStatusCode.OK, result.response)
        } else {
            call.respond(result.httpStatus, result.error!!)
        }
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

        val result = authService.login(body.phoneNumber, body.otp)
        if (result.response != null) {
            call.respond(HttpStatusCode.OK, result.response)
        } else {
            call.respond(result.httpStatus, result.error!!)
        }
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

        val result = authService.refresh(body.refreshToken)
        if (result.response != null) {
            call.respond(HttpStatusCode.OK, result.response)
        } else {
            call.respond(result.httpStatus, result.error!!)
        }
    }
}

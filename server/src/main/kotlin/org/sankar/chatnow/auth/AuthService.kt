package org.sankar.chatnow.auth

/** Basic E.164 phone validation: starts with +, 8–15 digits total. */
private fun isValidPhone(phone: String): Boolean =
    phone.matches(Regex("""^\+[1-9]\d{7,14}$"""))

/**
 * Coordinating service for auth operations — wraps stores and business logic
 * that previously lived in [AuthRoutes].
 */
class AuthService(
    private val jwtService: JwtService,
    private val userStore: UserStore = UserStore.Default,
    private val refreshTokenStore: RefreshTokenStore = RefreshTokenStore.Default,
) {
    val loginRateLimiter = RateLimiter(maxAttempts = 5, windowSeconds = 300)
    val registerRateLimiter = RateLimiter(maxAttempts = 3, windowSeconds = 600)

    data class RegisterResult(
        val response: AuthResponse?,
        val error: ErrorResponse?,
        val httpStatus: io.ktor.http.HttpStatusCode,
    )

    data class LoginResult(
        val response: AuthResponse?,
        val error: ErrorResponse?,
        val httpStatus: io.ktor.http.HttpStatusCode,
    )

    data class RecoverResult(
        val response: AuthResponse?,
        val error: ErrorResponse?,
        val httpStatus: io.ktor.http.HttpStatusCode,
    )

    data class RefreshResult(
        val response: AuthResponse?,
        val error: ErrorResponse?,
        val httpStatus: io.ktor.http.HttpStatusCode,
    )

    fun register(phoneNumber: String): RegisterResult {
        if (!isValidPhone(phoneNumber)) {
            return RegisterResult(null, ErrorResponse("invalid_phone", "Phone number must be in E.164 format (e.g. +919876543210)"), io.ktor.http.HttpStatusCode.BadRequest)
        }
        if (!registerRateLimiter.tryAcquire(phoneNumber)) {
            return RegisterResult(null, ErrorResponse("rate_limited", "Too many registration attempts. Try again later."), io.ktor.http.HttpStatusCode.TooManyRequests)
        }
        if (userStore.exists(phoneNumber)) {
            return RegisterResult(null, ErrorResponse("already_registered", "This phone number is already registered. Use /auth/recover to regain access."), io.ktor.http.HttpStatusCode.Conflict)
        }

        val totpSecret = TotpService.generateSecret()
        userStore.register(phoneNumber, totpSecret)

        val response = jwtService.generateTokens(phoneNumber, totpSecret = totpSecret)
        return RegisterResult(response, null, io.ktor.http.HttpStatusCode.OK)
    }

    fun login(phoneNumber: String, otp: String): LoginResult {
        val user = userStore.findByPhone(phoneNumber)
            ?: return LoginResult(null, ErrorResponse("not_registered", "Phone number not found."), io.ktor.http.HttpStatusCode.NotFound)

        if (!loginRateLimiter.tryAcquire(phoneNumber)) {
            return LoginResult(null, ErrorResponse("rate_limited", "Too many login attempts. Try again later."), io.ktor.http.HttpStatusCode.TooManyRequests)
        }

        if (!TotpService.verify(user.totpSecret, otp)) {
            return LoginResult(null, ErrorResponse("invalid_totp", "Invalid or expired TOTP code."), io.ktor.http.HttpStatusCode.Unauthorized)
        }

        loginRateLimiter.reset(phoneNumber)
        return LoginResult(jwtService.generateTokens(phoneNumber), null, io.ktor.http.HttpStatusCode.OK)
    }

    fun recover(phoneNumber: String): RecoverResult {
        val user = userStore.findByPhone(phoneNumber)
            ?: return RecoverResult(null, ErrorResponse("not_registered", "No account found for this phone number. Use /auth/register."), io.ktor.http.HttpStatusCode.NotFound)

        if (!registerRateLimiter.tryAcquire("recover:${phoneNumber}")) {
            return RecoverResult(null, ErrorResponse("rate_limited", "Too many recovery attempts. Try again later."), io.ktor.http.HttpStatusCode.TooManyRequests)
        }

        val newSecret = TotpService.generateSecret()
        userStore.rotateSecret(phoneNumber, newSecret)
        refreshTokenStore.invalidateAll(phoneNumber)

        val response = jwtService.generateTokens(phoneNumber, totpSecret = newSecret)
        return RecoverResult(response, null, io.ktor.http.HttpStatusCode.OK)
    }

    fun refresh(refreshToken: String): RefreshResult {
        val phone = jwtService.validateRefreshToken(refreshToken)
            ?: return RefreshResult(null, ErrorResponse("invalid_token", "Refresh token is invalid or expired."), io.ktor.http.HttpStatusCode.Unauthorized)

        val jti = jwtService.extractJti(refreshToken)
            ?: return RefreshResult(null, ErrorResponse("invalid_token", "Could not extract token ID."), io.ktor.http.HttpStatusCode.Unauthorized)

        if (!refreshTokenStore.consume(jti)) {
            refreshTokenStore.invalidateAll(phone)
            return RefreshResult(null, ErrorResponse("token_reused", "Refresh token has already been used. All sessions have been invalidated."), io.ktor.http.HttpStatusCode.Unauthorized)
        }

        return RefreshResult(jwtService.generateTokens(phone), null, io.ktor.http.HttpStatusCode.OK)
    }

    fun getUsers(): List<UserRecord> = userStore.findAll()
    fun searchUsers(query: String): List<UserRecord> = userStore.search(query)
}

package org.sankar.chatnow

import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.Json
import org.sankar.chatnow.auth.JwtService
import org.sankar.chatnow.auth.TelegramSender
import org.sankar.chatnow.auth.authRoutes

fun main() {
    val server = embeddedServer(Netty, port = 8080, host = "0.0.0.0", module = Application::module)
    Runtime.getRuntime().addShutdownHook(Thread { server.stop(10_000, 5_000) })
    server.start(wait = true)
}

fun Application.module() {
    // ─── Dependencies ──────────────────────────────────────────────────────────
    val jwtSecret = System.getenv("JWT_SECRET")
        ?: error("JWT_SECRET environment variable is not set. Use at least 32 random characters.")
    val telegramToken = System.getenv("TELEGRAM_BOT_TOKEN")
        ?: error("TELEGRAM_BOT_TOKEN environment variable is not set.")

    val jwtService = JwtService(jwtSecret)
    val telegramSender = TelegramSender(telegramToken)

    // ─── Plugins ───────────────────────────────────────────────────────────────
    install(ContentNegotiation) {
        json(Json {
            prettyPrint = false
            isLenient = false
            ignoreUnknownKeys = true
        })
    }

    install(Authentication) {
        jwt("jwt-auth") {
            validate { credential ->
                val phone = jwtService.validateAccessToken(credential.payload.getClaim("token")?.asString() ?: "")
                if (phone != null) JWTPrincipal(credential.payload) else null
            }
        }
    }

    // ─── Routing ───────────────────────────────────────────────────────────────
    routing {
        // Public routes
        get("/") {
            call.respondText(sayHello("Ktor"))
        }

        // Auth routes (register, verify, login, recover, refresh, telegram webhook)
        authRoutes(jwtService, telegramSender)

        // Protected routes — require valid JWT access token
        authenticate("jwt-auth") {
            get("/api/me") {
                val principal = call.principal<JWTPrincipal>()
                val phone = principal?.payload?.getClaim("phone")?.asString()
                call.respondText("Hello, $phone!")
            }
        }
    }
}
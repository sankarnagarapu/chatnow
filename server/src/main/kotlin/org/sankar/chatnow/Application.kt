package org.sankar.chatnow

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.sankar.chatnow.auth.AuthService
import org.sankar.chatnow.auth.JwtService
import org.sankar.chatnow.auth.authRoutes
import org.sankar.chatnow.chat.ChatService
import org.sankar.chatnow.chat.chatRoutes
import org.sankar.chatnow.db.DatabaseConfig
import org.sankar.chatnow.db.DatabaseManager
import java.io.File

/**
 * Loads the JWT secret from the environment variable first.
 * Falls back to the auto-generated [jwtSecretFile] (created by Gradle's generateJwtSecret task).
 */
private fun resolveJwtSecretFile(): File {
    val candidates = listOf(File("server/.jwt_secret"), File(".jwt_secret"))
    return candidates.firstOrNull { it.exists() }
        ?: error(
            "JWT_SECRET environment variable is not set and neither ${candidates[0].path} nor ${candidates[1].path} exist. " +
                "Run Gradle 'generateJwtSecret' task first or set the JWT_SECRET env var."
        )
}

private fun loadJwtSecret(): String =
    System.getenv("JWT_SECRET") ?: run {
        val file = resolveJwtSecretFile()
        file.readText().trim().also {
            require(it.length >= 32) { "JWT secret in ${file.path} is too short (need >= 32 chars)" }
        }
    }

fun main() {
    val jwtSecret = loadJwtSecret()

    DatabaseManager.init()

    val server = embeddedServer(Netty, port = 8080, host = "0.0.0.0") {
        module(jwtSecret)
    }
    Runtime.getRuntime().addShutdownHook(Thread {
        server.stop(10_000, 5_000)
        DatabaseManager.close()
    })
    server.start(wait = true)
}

fun Application.module(jwtSecret: String = loadJwtSecret()) {
    val jwtService = JwtService(jwtSecret)
    val authService = AuthService(jwtService)
    val chatService = ChatService()

    // ─── Plugins ───────────────────────────────────────────────────────────────
    install(ContentNegotiation) {
        json(Json {
            prettyPrint = false
            isLenient = false
            ignoreUnknownKeys = true
        })
    }

    install(WebSockets) {
        pingPeriod = 30.seconds // matches client heartbeat
        timeout = 15.seconds
        maxFrameSize = Long.MAX_VALUE
        masking = false
    }

    install(Authentication) {
        jwt("jwt-auth") {
            realm = "chatnow"
            verifier(
                JWT.require(Algorithm.HMAC256(jwtSecret))
                    .acceptLeeway(5)
                    .build()
            )
            validate { credential ->
                val phone = credential.payload.getClaim("phone")?.asString()
                if (phone != null) JWTPrincipal(credential.payload) else null
            }
        }
    }

    // ─── Routing ───────────────────────────────────────────────────────────────
    routing {
        get("/") {
            call.respondText(sayHello("Ktor"))
        }

        get("/health") {
            val dbHealthy = DatabaseManager.ping()
            val stats = DatabaseManager.poolStats
            call.respond(
                if (dbHealthy) io.ktor.http.HttpStatusCode.OK else io.ktor.http.HttpStatusCode.ServiceUnavailable,
                HealthResponse(
                    status = if (dbHealthy) "ok" else "degraded",
                    database = dbHealthy,
                    pool = if (stats != null) PoolStatsResponse(
                        active = stats.active,
                        idle = stats.idle,
                        total = stats.total,
                        waiting = stats.waiting,
                    ) else null,
                )
            )
        }

        authRoutes(authService)
        chatRoutes(jwtService, chatService)

        authenticate("jwt-auth") {
            get("/api/me") {
                val principal = call.principal<JWTPrincipal>()
                val phone = principal?.payload?.getClaim("phone")?.asString()
                call.respondText("Hello, $phone!")
            }
        }
    }
}

@Serializable
data class HealthResponse(
    val status: String,
    val database: Boolean,
    val pool: PoolStatsResponse? = null,
)

@Serializable
data class PoolStatsResponse(
    val active: Int,
    val idle: Int,
    val total: Int,
    val waiting: Int,
)

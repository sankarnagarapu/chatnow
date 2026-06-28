package org.sankar.chatnow.db

import java.io.File

/**
 * Database connection configuration.
 *
 * Resolution order:
 * 1. Environment variable DATABASE_URL (full JDBC URL, e.g. jdbc:postgresql://localhost:5432/chatnow)
 * 2. Fallback to local H2 in-memory database (PostgreSQL-compatible mode).
 *
 * For local development, just start the server — no PostgreSQL needed.
 * Set DATABASE_URL to connect to a real PostgreSQL instance.
 */
data class DatabaseConfig(
    val jdbcUrl: String,
    val username: String,
    val password: String,
    val driverClassName: String = "org.postgresql.Driver",
    val maximumPoolSize: Int = 10,
    val minimumIdle: Int = 2,
    val idleTimeoutMs: Long = 30_000,
    val maxLifetimeMs: Long = 600_000,
    val connectionTimeoutMs: Long = 10_000,
) {
    companion object {
        /** Load configuration from environment variables with local H2 fallback. */
        fun fromEnv(): DatabaseConfig {
            val explicitUrl = System.getenv("DATABASE_URL")

            if (explicitUrl != null) {
                return DatabaseConfig(
                    jdbcUrl = explicitUrl,
                    username = System.getenv("DATABASE_USER") ?: "chatnow",
                    password = resolvePassword(),
                )
            }

            // Local development: H2 in PostgreSQL-compatible mode
            return DatabaseConfig(
                jdbcUrl = "jdbc:h2:mem:chatnow;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
                username = "sa",
                password = "",
                driverClassName = "org.h2.Driver",
            )
        }

        private fun resolvePassword(): String {
            val fromEnv = System.getenv("DATABASE_PASSWORD")
            if (fromEnv != null) return fromEnv

            val candidates = listOf(File("server/.pg_password"), File(".pg_password"))
            val file = candidates.firstOrNull { it.exists() }
            if (file != null) {
                return file.readText().trim()
            }

            // Default for local development
            return "chatnow_dev"
        }
    }
}

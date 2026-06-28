package org.sankar.chatnow.db

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import java.sql.Connection
import javax.sql.DataSource

/**
 * Manages the HikariCP connection pool and Flyway schema migrations.
 * Call [init] once at application startup, [close] during graceful shutdown.
 */
object DatabaseManager {

    private var dataSource: HikariDataSource? = null

    /**
     * The active pooled [DataSource], available after [init] has been called.
     * @throws IllegalStateException if accessed before [init]
     */
    val pool: DataSource
        get() = dataSource ?: error("DatabaseManager has not been initialized. Call DatabaseManager.init() first.")

    /** Exposes HikariCP pool stats for the health endpoint. */
    val poolStats: PoolStats?
        get() {
            val ds = dataSource ?: return null
            return PoolStats(
                active = ds.hikariPoolMXBean?.activeConnections ?: 0,
                idle = ds.hikariPoolMXBean?.idleConnections ?: 0,
                total = ds.hikariPoolMXBean?.totalConnections ?: 0,
                waiting = ds.hikariPoolMXBean?.threadsAwaitingConnection ?: 0,
            )
        }

    /**
     * Initialize the connection pool and run Flyway migrations.
     *
     * @param config database connection configuration (defaults to env-var resolution)
     * @param runMigrations if true, runs Flyway to apply pending migrations
     */
    fun init(
        config: DatabaseConfig = DatabaseConfig.fromEnv(),
        runMigrations: Boolean = true,
    ) {
        if (dataSource != null) return // already initialized

        val hikariConfig = HikariConfig().apply {
            jdbcUrl = config.jdbcUrl
            username = config.username
            password = config.password
            driverClassName = config.driverClassName
            maximumPoolSize = config.maximumPoolSize
            minimumIdle = config.minimumIdle
            idleTimeout = config.idleTimeoutMs
            maxLifetime = config.maxLifetimeMs
            connectionTimeout = config.connectionTimeoutMs
            connectionTestQuery = "SELECT 1"
            validate()
        }

        val ds = HikariDataSource(hikariConfig)
        dataSource = ds

        if (runMigrations) {
            runFlywayMigrations(ds)
        }
    }

    /**
     * Close the connection pool. Call during graceful shutdown.
     */
    fun close() {
        dataSource?.close()
        dataSource = null
    }

    /**
     * Execute a block with a JDBC connection from the pool.
     * The connection is automatically returned to the pool after the block completes.
     */
    fun <T> withConnection(block: (Connection) -> T): T {
        val conn = pool.connection
        try {
            return block(conn)
        } finally {
            conn.close()
        }
    }

    /** Ping the database to verify connectivity. Returns true if reachable. */
    fun ping(): Boolean = try {
        withConnection { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute("SELECT 1")
            }
        }
        true
    } catch (_: Exception) {
        false
    }

    private fun runFlywayMigrations(dataSource: DataSource) {
        Flyway.configure()
            .dataSource(dataSource)
            .baselineOnMigrate(true)
            .load()
            .migrate()
    }
}

data class PoolStats(
    val active: Int,
    val idle: Int,
    val total: Int,
    val waiting: Int,
)

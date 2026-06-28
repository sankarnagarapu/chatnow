package org.sankar.chatnow

import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import kotlin.test.*
import org.sankar.chatnow.db.DatabaseConfig
import org.sankar.chatnow.db.DatabaseManager

class ApplicationTest {

    @BeforeTest
    fun setupDatabase() {
        // Use H2 in-memory database for tests (PostgreSQL-compatible mode)
        DatabaseManager.init(
            config = DatabaseConfig(
                jdbcUrl = "jdbc:h2:mem:test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
                username = "sa",
                password = "",
                driverClassName = "org.h2.Driver",
            ),
            runMigrations = true,
        )
    }

    @AfterTest
    fun cleanupDatabase() {
        DatabaseManager.close()
    }

    @Test
    fun testRoot() = testApplication {
        application {
            module(jwtSecret = "test-jwt-secret-at-least-32-chars-long!!")
        }
        val response = client.get("/")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("Hello, Ktor!", response.bodyAsText())
    }
}

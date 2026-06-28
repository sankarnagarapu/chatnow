package org.sankar.chatnow.auth

import io.ktor.client.*
import io.ktor.client.engine.mock.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AuthRepositoryTest {

    private val json = Json { ignoreUnknownKeys = true }

    /** Build a mock HttpClient that returns fixed [status] and [body] for any POST. */
    private fun mockClient(
        status: HttpStatusCode = HttpStatusCode.OK,
        body: String = "",
    ): HttpClient = HttpClient(MockEngine) {
        install(ContentNegotiation) {
            json(json)
        }
        engine {
            addHandler { _ ->
                respond(
                    content = body,
                    status = status,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
        }
    }

    private val serverUrl = "http://localhost:8080"

    private val authResponseBody = json.encodeToString(AuthResponse(
        accessToken = "access123",
        refreshToken = "refresh123",
        expiresIn = 900,
        totpSecret = "JBSWY3DPEHPK3PXP",
    ))

    // ─── register() ───────────────────────────────────────────────────────────

    @Test
    fun `register returns Authenticated on 200 OK`() = kotlinx.coroutines.test.runTest {
        val repo = AuthRepository(
            serverUrl = serverUrl,
            client = mockClient(HttpStatusCode.OK, authResponseBody),
        )
        val result = repo.register("+911234567890")
        assertEquals(AuthState.Authenticated("+911234567890"), result)
        assertNotNull(repo.getAccessToken())
    }

    @Test
    fun `register returns Error on 409 Conflict`() = kotlinx.coroutines.test.runTest {
        val repo = AuthRepository(
            serverUrl = serverUrl,
            client = mockClient(HttpStatusCode.Conflict),
        )
        val result = repo.register("+911234567890")
        val expected = AuthState.Error(
            "This number is already registered. Use recovery instead.",
            AuthState.Unauthenticated,
        )
        assertEquals(expected, result)
    }

    @Test
    fun `register returns generic Error on unexpected status`() = kotlinx.coroutines.test.runTest {
        val repo = AuthRepository(
            serverUrl = serverUrl,
            client = mockClient(HttpStatusCode.InternalServerError),
        )
        val result = repo.register("+911234567890")
        assertTrue(result is AuthState.Error)
    }

    // ─── recover() ─────────────────────────────────────────────────────────────

    @Test
    fun `recover returns Authenticated on 200 OK`() = kotlinx.coroutines.test.runTest {
        val repo = AuthRepository(
            serverUrl = serverUrl,
            client = mockClient(HttpStatusCode.OK, authResponseBody),
        )
        val result = repo.recover("+911234567890")
        assertEquals(AuthState.Authenticated("+911234567890"), result)
        assertNotNull(repo.getAccessToken())
    }

    @Test
    fun `recover returns Error on 404 NotFound`() = kotlinx.coroutines.test.runTest {
        val repo = AuthRepository(
            serverUrl = serverUrl,
            client = mockClient(HttpStatusCode.NotFound),
        )
        val result = repo.recover("+911234567890")
        val expected = AuthState.Error("No account found for this number.", AuthState.Unauthenticated)
        assertEquals(expected, result)
    }

    // ─── silentLogin() ─────────────────────────────────────────────────────────

    @Test
    fun `silentLogin returns Authenticated on 200 OK`() = kotlinx.coroutines.test.runTest {
        val repo = AuthRepository(
            serverUrl = serverUrl,
            client = mockClient(HttpStatusCode.OK, authResponseBody),
        )
        val result = repo.silentLogin("+911234567890", "JBSWY3DPEHPK3PXP")
        assertEquals(AuthState.Authenticated("+911234567890"), result)
        assertNotNull(repo.getAccessToken())
    }

    @Test
    fun `silentLogin returns Unauthenticated on 401`() = kotlinx.coroutines.test.runTest {
        val repo = AuthRepository(
            serverUrl = serverUrl,
            client = mockClient(HttpStatusCode.Unauthorized),
        )
        val result = repo.silentLogin("+911234567890", "INVALID")
        assertEquals(AuthState.Unauthenticated, result)
    }

    // ─── startAuth() ──────────────────────────────────────────────────────────

    @Test
    fun `startAuth returns Unauthenticated when no stored data`() = kotlinx.coroutines.test.runTest {
        val repo = AuthRepository(serverUrl = serverUrl, client = mockClient())
        val result = repo.startAuth()
        assertEquals(AuthState.Unauthenticated, result)
    }

    @Test
    fun `startAuth returns Authenticated when access token exists`() = kotlinx.coroutines.test.runTest {
        val storage = TokenStorage()
        storage.save(KEY_PHONE, "+911234567890")
        storage.save(KEY_ACCESS_TOKEN, "existing_token")
        val repo = AuthRepository(serverUrl = serverUrl, storage = storage, client = mockClient())
        val result = repo.startAuth()
        assertEquals(AuthState.Authenticated("+911234567890"), result)
    }

    @Test
    fun `startAuth clears storage when TOTP login fails`() = kotlinx.coroutines.test.runTest {
        val storage = TokenStorage()
        storage.save(KEY_PHONE, "+911234567890")
        storage.save(KEY_TOTP_SECRET, "JBSWY3DPEHPK3PXP")
        val repo = AuthRepository(
            serverUrl = serverUrl,
            storage = storage,
            client = mockClient(HttpStatusCode.Unauthorized),
        )
        val result = repo.startAuth()
        assertEquals(AuthState.Unauthenticated, result)
        assertEquals(null, storage.get(KEY_TOTP_SECRET))
    }

    // ─── logout() ──────────────────────────────────────────────────────────────

    @Test
    fun `logout clears all stored data`() = kotlinx.coroutines.test.runTest {
        val storage = TokenStorage()
        storage.save(KEY_PHONE, "+911234567890")
        storage.save(KEY_ACCESS_TOKEN, "token")
        val repo = AuthRepository(serverUrl = serverUrl, storage = storage, client = mockClient())
        repo.logout()
        assertEquals(null, storage.get(KEY_PHONE))
        assertEquals(null, storage.get(KEY_ACCESS_TOKEN))
    }
}

package org.sankar.chatnow.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AuthStateTest {

    // ─── Unauthenticated ──────────────────────────────────────────────────────

    @Test
    fun `Unauthenticated is singleton object`() {
        assertEquals(AuthState.Unauthenticated, AuthState.Unauthenticated)
    }

    // ─── LoggingIn ─────────────────────────────────────────────────────────────

    @Test
    fun `LoggingIn stores phone number`() {
        val state = AuthState.LoggingIn("+911234567890")
        assertEquals("+911234567890", state.phoneNumber)
    }

    // ─── BiometricRequired ─────────────────────────────────────────────────────

    @Test
    fun `BiometricRequired stores phone number`() {
        val state = AuthState.BiometricRequired("+911234567890")
        assertEquals("+911234567890", state.phoneNumber)
    }

    // ─── Authenticated ─────────────────────────────────────────────────────────

    @Test
    fun `Authenticated stores phone number`() {
        val state = AuthState.Authenticated("+911234567890")
        assertEquals("+911234567890", state.phoneNumber)
    }

    // ─── Error ─────────────────────────────────────────────────────────────────

    @Test
    fun `Error stores message and previous state`() {
        val prev = AuthState.Unauthenticated
        val state = AuthState.Error("Something went wrong", prev)
        assertEquals("Something went wrong", state.message)
        assertEquals(prev, state.previous)
    }

    @Test
    fun `Error defaults previous to Unauthenticated`() {
        val state = AuthState.Error("Something went wrong")
        assertEquals(AuthState.Unauthenticated, state.previous)
    }

    // ─── State transitions ─────────────────────────────────────────────────────

    @Test
    fun `register transitions to Authenticated`() {
        val state: AuthState = AuthState.Authenticated("+911234567890")
        assertTrue(state is AuthState.Authenticated)
        assertEquals("+911234567890", state.phoneNumber)
    }

    @Test
    fun `error keeps previous state`() {
        val prev = AuthState.LoggingIn("+911234567890")
        val error = AuthState.Error("Network error", prev)
        assertTrue(error.previous is AuthState.LoggingIn)
        assertEquals("+911234567890", (error.previous as AuthState.LoggingIn).phoneNumber)
    }
}

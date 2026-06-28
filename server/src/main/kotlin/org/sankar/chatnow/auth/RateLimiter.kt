package org.sankar.chatnow.auth

import java.time.Clock
import java.time.Instant

/**
 * Simple in-memory rate limiter using a sliding window per key.
 *
 * Tracks recent events (e.g. TOTP login attempts) per phone number or IP.
 * Thread-safe via synchronized access.
 */
class RateLimiter(
    private val maxAttempts: Int = 5,
    private val windowSeconds: Long = 300, // 5 minutes
    private val clock: Clock = Clock.systemUTC(),
) {
    private val attempts = mutableMapOf<String, MutableList<Instant>>()

    /**
     * Check if [key] has exceeded the rate limit.
     * Records the attempt and returns true if the action is allowed.
     */
    @Synchronized
    fun tryAcquire(key: String): Boolean {
        val now = Instant.now(clock)
        val cutoff = now.minusSeconds(windowSeconds)

        val entries = attempts.getOrPut(key) { mutableListOf() }

        // Remove expired entries
        entries.removeAll { it.isBefore(cutoff) }

        if (entries.size >= maxAttempts) return false

        entries.add(now)
        return true
    }

    /** Get how many attempts remain for [key] in the current window. */
    @Synchronized
    fun remainingAttempts(key: String): Int {
        val now = Instant.now(clock)
        val cutoff = now.minusSeconds(windowSeconds)

        val entries = attempts[key] ?: return maxAttempts
        entries.removeAll { it.isBefore(cutoff) }

        return (maxAttempts - entries.size).coerceAtLeast(0)
    }

    /** Get the retry-after delay in seconds for a blocked key. */
    @Synchronized
    fun retryAfterSeconds(key: String): Long {
        val now = Instant.now(clock)
        val entries = attempts[key] ?: return 0
        val oldest = entries.minOrNull() ?: return 0
        val windowEnd = oldest.plusSeconds(windowSeconds)
        return (windowEnd.epochSecond - now.epochSecond).coerceAtLeast(0)
    }

    /** Reset the rate limit for a key (e.g. on successful login). */
    @Synchronized
    fun reset(key: String) {
        attempts.remove(key)
    }
}

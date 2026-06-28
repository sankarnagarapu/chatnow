package org.sankar.chatnow.auth

import org.sankar.chatnow.db.DatabaseManager
import org.sankar.chatnow.db.Schema
import java.sql.Timestamp
import java.time.Clock
import java.time.LocalDateTime

/**
 * Tracks issued refresh token JTIs for rotation (single-use).
 *
 * When a refresh token is exchanged, its JTI is consumed from this table
 * so it cannot be replayed. A new refresh token (with a fresh JTI) is
 * issued in its place.
 */
object RefreshTokenStore {
    private val clock: Clock = Clock.systemUTC()

    /** Record a newly-issued refresh token JTI in the database. */
    fun consume(jti: String, phoneNumber: String, expiresAt: LocalDateTime) {
        val now = Timestamp.valueOf(LocalDateTime.now(clock))
        DatabaseManager.withConnection { conn ->
            conn.prepareStatement(
                """INSERT INTO ${Schema.RefreshTokens.TABLE}
                   (${Schema.RefreshTokens.JTI}, ${Schema.RefreshTokens.PHONE_NUMBER},
                    ${Schema.RefreshTokens.EXPIRES_AT}, ${Schema.RefreshTokens.CREATED_AT})
                   VALUES (?, ?, ?, ?)"""
            ).use { stmt ->
                stmt.setString(1, jti)
                stmt.setString(2, phoneNumber)
                stmt.setTimestamp(3, Timestamp.valueOf(expiresAt))
                stmt.setTimestamp(4, now)
                stmt.executeUpdate()
            }
        }
    }

    /**
     * Attempt to consume a refresh token JTI.
     * Returns true if the JTI was valid and has been consumed (deleted).
     * Returns false if the JTI was already consumed or never existed.
     */
    fun consume(jti: String): Boolean = DatabaseManager.withConnection { conn ->
        val deleted = conn.prepareStatement(
            """DELETE FROM ${Schema.RefreshTokens.TABLE}
               WHERE ${Schema.RefreshTokens.JTI} = ?"""
        ).use { stmt ->
            stmt.setString(1, jti)
            stmt.executeUpdate()
        }
        deleted > 0
    }

    /** Delete all refresh tokens for a user (e.g. on device recovery). */
    fun invalidateAll(phoneNumber: String) {
        DatabaseManager.withConnection { conn ->
            conn.prepareStatement(
                """DELETE FROM ${Schema.RefreshTokens.TABLE}
                   WHERE ${Schema.RefreshTokens.PHONE_NUMBER} = ?"""
            ).use { stmt ->
                stmt.setString(1, phoneNumber)
                stmt.executeUpdate()
            }
        }
    }

    /** Periodic cleanup of expired tokens (optional, called by scheduler or on each refresh). */
    fun removeExpired() {
        DatabaseManager.withConnection { conn ->
            conn.prepareStatement(
                """DELETE FROM ${Schema.RefreshTokens.TABLE}
                   WHERE ${Schema.RefreshTokens.EXPIRES_AT} < CURRENT_TIMESTAMP"""
            ).use { it.executeUpdate() }
        }
    }
}

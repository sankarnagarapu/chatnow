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
interface RefreshTokenStore {

    fun consume(jti: String, phoneNumber: String, expiresAt: LocalDateTime)
    fun consume(jti: String): Boolean
    fun invalidateAll(phoneNumber: String)
    fun removeExpired()

    object Default : RefreshTokenStore {
        private val clock: Clock = Clock.systemUTC()

        override fun consume(jti: String, phoneNumber: String, expiresAt: LocalDateTime) {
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

        override fun consume(jti: String): Boolean = DatabaseManager.withConnection { conn ->
            val deleted = conn.prepareStatement(
                """DELETE FROM ${Schema.RefreshTokens.TABLE}
               WHERE ${Schema.RefreshTokens.JTI} = ?"""
            ).use { stmt ->
                stmt.setString(1, jti)
                stmt.executeUpdate()
            }
            deleted > 0
        }

        override fun invalidateAll(phoneNumber: String) {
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

        override fun removeExpired() {
            DatabaseManager.withConnection { conn ->
                conn.prepareStatement(
                    """DELETE FROM ${Schema.RefreshTokens.TABLE}
                   WHERE ${Schema.RefreshTokens.EXPIRES_AT} < CURRENT_TIMESTAMP"""
                ).use { it.executeUpdate() }
            }
        }
    }
}

package org.sankar.chatnow.auth

import org.sankar.chatnow.db.DatabaseManager
import org.sankar.chatnow.db.Schema
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Clock
import java.time.LocalDateTime

/**
 * Registered user record returned from [UserStore].
 */
data class UserRecord(
    val phoneNumber: String,
    val totpSecret: String,
)

/**
 * PostgreSQL-backed store for registered users.
 * All operations use raw JDBC via [DatabaseManager.withConnection].
 */
object UserStore {
    private val clock: Clock = Clock.systemUTC()

    /**
     * Register a new user.
     */
    fun register(phoneNumber: String, totpSecret: String): UserRecord {
        val now = Timestamp.valueOf(LocalDateTime.now(clock))
        DatabaseManager.withConnection { conn ->
            conn.prepareStatement(
                """INSERT INTO ${Schema.Users.TABLE} (${Schema.Users.PHONE_NUMBER}, ${Schema.Users.TOTP_SECRET}, ${Schema.Users.CREATED_AT}, ${Schema.Users.UPDATED_AT})
                   VALUES (?, ?, ?, ?)"""
            ).use { stmt ->
                stmt.setString(1, phoneNumber)
                stmt.setString(2, totpSecret)
                stmt.setTimestamp(3, now)
                stmt.setTimestamp(4, now)
                stmt.executeUpdate()
            }
        }
        return UserRecord(phoneNumber = phoneNumber, totpSecret = totpSecret)
    }

    /**
     * Find a user by phone number. Returns null if not found.
     */
    fun findByPhone(phoneNumber: String): UserRecord? = DatabaseManager.withConnection { conn ->
        conn.prepareStatement(
            """SELECT ${Schema.Users.PHONE_NUMBER}, ${Schema.Users.TOTP_SECRET}
               FROM ${Schema.Users.TABLE}
               WHERE ${Schema.Users.PHONE_NUMBER} = ?"""
        ).use { stmt ->
            stmt.setString(1, phoneNumber)
            stmt.executeQuery().use { rs ->
                if (rs.next()) rs.toUserRecord() else null
            }
        }
    }

    /**
     * Check if a phone number is already registered.
     */
    fun exists(phoneNumber: String): Boolean = DatabaseManager.withConnection { conn ->
        conn.prepareStatement(
            """SELECT COUNT(*)
               FROM ${Schema.Users.TABLE}
               WHERE ${Schema.Users.PHONE_NUMBER} = ?"""
        ).use { stmt ->
            stmt.setString(1, phoneNumber)
            stmt.executeQuery().use { rs ->
                rs.next() && rs.getInt(1) > 0
            }
        }
    }

    /**
     * Called during device recovery — rotates the TOTP secret.
     */
    fun rotateSecret(phoneNumber: String, newSecret: String) {
        val now = Timestamp.valueOf(LocalDateTime.now(clock))
        DatabaseManager.withConnection { conn ->
            conn.prepareStatement(
                """UPDATE ${Schema.Users.TABLE}
                   SET ${Schema.Users.TOTP_SECRET} = ?, ${Schema.Users.UPDATED_AT} = ?
                   WHERE ${Schema.Users.PHONE_NUMBER} = ?"""
            ).use { stmt ->
                stmt.setString(1, newSecret)
                stmt.setTimestamp(2, now)
                stmt.setString(3, phoneNumber)
                stmt.executeUpdate()
            }
        }
    }

    /**
     * List all registered users.
     */
    fun findAll(): List<UserRecord> = DatabaseManager.withConnection { conn ->
        conn.prepareStatement(
            """SELECT ${Schema.Users.PHONE_NUMBER}, ${Schema.Users.TOTP_SECRET}
               FROM ${Schema.Users.TABLE}
               ORDER BY ${Schema.Users.CREATED_AT} DESC"""
        ).use { stmt ->
            stmt.executeQuery().use { rs ->
                val records = mutableListOf<UserRecord>()
                while (rs.next()) records.add(rs.toUserRecord())
                records
            }
        }
    }

    /**
     * Search registered users by phone number prefix.
     */
    fun search(query: String): List<UserRecord> = DatabaseManager.withConnection { conn ->
        conn.prepareStatement(
            """SELECT ${Schema.Users.PHONE_NUMBER}, ${Schema.Users.TOTP_SECRET}
               FROM ${Schema.Users.TABLE}
               WHERE ${Schema.Users.PHONE_NUMBER} LIKE ?
               ORDER BY ${Schema.Users.CREATED_AT} DESC
               LIMIT 50"""
        ).use { stmt ->
            stmt.setString(1, "%$query%")
            stmt.executeQuery().use { rs ->
                val records = mutableListOf<UserRecord>()
                while (rs.next()) records.add(rs.toUserRecord())
                records
            }
        }
    }

    private fun ResultSet.toUserRecord() = UserRecord(
        phoneNumber = getString(Schema.Users.PHONE_NUMBER),
        totpSecret = getString(Schema.Users.TOTP_SECRET),
    )
}

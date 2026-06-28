package org.sankar.chatnow.auth

import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory store for registered users.
 * Maps phone number → [UserRecord].
 *
 * In production this should be replaced with a database (e.g. Exposed + PostgreSQL).
 */
data class UserRecord(
    val phoneNumber: String,
    /** Base32-encoded TOTP secret shared with the user's device. */
    val totpSecret: String,
    /** Telegram chat_id captured when the user sends /start to the bot. */
    val telegramChatId: Long? = null,
)

object UserStore {
    private val users = ConcurrentHashMap<String, UserRecord>()

    fun register(phoneNumber: String, totpSecret: String): UserRecord {
        val record = UserRecord(phoneNumber = phoneNumber, totpSecret = totpSecret)
        users[phoneNumber] = record
        return record
    }

    fun findByPhone(phoneNumber: String): UserRecord? = users[phoneNumber]

    fun exists(phoneNumber: String): Boolean = users.containsKey(phoneNumber)

    fun linkTelegram(phoneNumber: String, chatId: Long) {
        users[phoneNumber]?.let { users[phoneNumber] = it.copy(telegramChatId = chatId) }
    }

    /** Called during device recovery — rotates the TOTP secret and clears old device binding. */
    fun rotateSecret(phoneNumber: String, newSecret: String) {
        users[phoneNumber]?.let { users[phoneNumber] = it.copy(totpSecret = newSecret) }
    }
}

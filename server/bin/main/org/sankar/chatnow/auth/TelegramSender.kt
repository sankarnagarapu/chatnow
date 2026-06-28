package org.sankar.chatnow.auth

import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class TelegramMessage(
    val chat_id: Long,
    val text: String,
    val parse_mode: String = "HTML",
)

@Serializable
private data class TelegramUpdate(
    val update_id: Long,
    val message: TelegramIncomingMessage? = null,
)

@Serializable
private data class TelegramIncomingMessage(
    val chat: TelegramChat,
    val text: String? = null,
    val contact: TelegramContact? = null,
)

@Serializable
private data class TelegramChat(val id: Long)

@Serializable
private data class TelegramContact(
    val phone_number: String,
    val first_name: String,
)

/**
 * Sends OTPs via Telegram Bot API.
 * [botToken] is loaded from the TELEGRAM_BOT_TOKEN environment variable.
 *
 * Setup (one-time for developer):
 *   1. Message @BotFather → /newbot → copy the token
 *   2. Set env var: TELEGRAM_BOT_TOKEN=<token>
 *   3. Users must DM the bot /start to register their chat_id with their phone number.
 */
class TelegramSender(private val botToken: String) {
    private val baseUrl = "https://api.telegram.org/bot$botToken"

    private val client = HttpClient(CIO) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
    }

    /**
     * Send a one-time OTP to the user's Telegram account.
     * Returns false if the user hasn't linked their Telegram (chat_id not known).
     */
    suspend fun sendOtp(chatId: Long, otp: String): Boolean {
        return try {
            val response = client.post("$baseUrl/sendMessage") {
                contentType(ContentType.Application.Json)
                setBody(
                    TelegramMessage(
                        chat_id = chatId,
                        text = """
                            🔐 <b>ChatNow verification code</b>
                            
                            Your one-time code is: <code>$otp</code>
                            
                            This code expires in 5 minutes. Do not share it with anyone.
                        """.trimIndent()
                    )
                )
            }
            response.status.isSuccess()
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Process incoming Telegram webhook updates.
     * When a user sends /start followed by their phone number, we link their chat_id.
     *
     * Bot conversation flow:
     *   User: /start
     *   Bot: "Please share your phone number to link your account."
     *   User: [shares phone via contact button]
     *   Bot: "Linked! You'll receive OTPs here."
     */
    suspend fun handleUpdate(updateJson: String) {
        val json = Json { ignoreUnknownKeys = true }
        val update = try {
            json.decodeFromString<TelegramUpdate>(updateJson)
        } catch (e: Exception) {
            return
        }

        val message = update.message ?: return
        val chatId = message.chat.id

        // If user shared a contact with their phone number, link it
        message.contact?.let { contact ->
            val phone = normalizePhone(contact.phone_number)
            if (UserStore.exists(phone)) {
                UserStore.linkTelegram(phone, chatId)
                client.post("$baseUrl/sendMessage") {
                    contentType(ContentType.Application.Json)
                    setBody(
                        TelegramMessage(
                            chat_id = chatId,
                            text = "✅ Your Telegram is now linked to your ChatNow account!"
                        )
                    )
                }
            } else {
                // Phone not registered yet — store pending and link after registration
                PendingTelegramLinks.add(phone, chatId)
                client.post("$baseUrl/sendMessage") {
                    contentType(ContentType.Application.Json)
                    setBody(
                        TelegramMessage(
                            chat_id = chatId,
                            text = "📝 Got it! Your Telegram will be linked when you register on ChatNow."
                        )
                    )
                }
            }
            return
        }

        // Handle /start command — ask user to share phone
        if (message.text?.startsWith("/start") == true) {
            client.post("$baseUrl/sendMessage") {
                contentType(ContentType.Application.Json)
                setBody(
                    TelegramMessage(
                        chat_id = chatId,
                        text = """
                            👋 Welcome to <b>ChatNow</b>!
                            
                            To receive one-time login codes here, please share your phone number using the button below, or type it in format: <code>+1234567890</code>
                        """.trimIndent()
                    )
                )
            }
        }

        // Handle manual phone number typed as text (e.g. "+919876543210")
        message.text?.let { text ->
            if (text.startsWith("+") && text.length in 8..15) {
                val phone = normalizePhone(text)
                if (UserStore.exists(phone)) {
                    UserStore.linkTelegram(phone, chatId)
                    client.post("$baseUrl/sendMessage") {
                        contentType(ContentType.Application.Json)
                        setBody(
                            TelegramMessage(
                                chat_id = chatId,
                                text = "✅ Linked! You'll now receive OTPs here."
                            )
                        )
                    }
                } else {
                    PendingTelegramLinks.add(phone, chatId)
                    client.post("$baseUrl/sendMessage") {
                        contentType(ContentType.Application.Json)
                        setBody(
                            TelegramMessage(
                                chat_id = chatId,
                                text = "📝 Got it! Your Telegram will be linked when you register on ChatNow."
                            )
                        )
                    }
                }
            }
        }
    }

    private fun normalizePhone(phone: String): String =
        "+" + phone.filter { it.isDigit() }
}

/** Holds Telegram chat IDs for users who linked before registering. */
object PendingTelegramLinks {
    private val pending = java.util.concurrent.ConcurrentHashMap<String, Long>()
    fun add(phone: String, chatId: Long) { pending[phone] = chatId }
    fun consume(phone: String): Long? = pending.remove(phone)
}

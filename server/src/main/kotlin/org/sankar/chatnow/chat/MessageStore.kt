package org.sankar.chatnow.chat

import org.sankar.chatnow.db.DatabaseManager
import org.sankar.chatnow.db.Schema
import java.sql.Timestamp
import java.time.Clock
import java.time.LocalDateTime
import java.util.UUID

interface MessageStore {

    fun sendMessage(
        conversationId: String,
        senderPhone: String,
        text: String?,
        attachments: List<AttachmentPayload>,
        replyToId: String?,
    ): MessageDto

    fun getMessages(conversationId: String, beforeId: String? = null, limit: Int = 30): List<MessageDto>

    fun markRead(conversationId: String, phone: String, lastReadMessageId: String)

    fun markDelivered(messageId: String, recipientPhone: String)

    fun votePoll(attachmentId: String, phone: String, selectedOptions: List<Int>)

    fun getPollResults(attachmentId: String): Map<String, List<Int>>

    object Default : MessageStore {
        private val clock: Clock = Clock.systemUTC()

        override fun sendMessage(
            conversationId: String,
            senderPhone: String,
            text: String?,
            attachments: List<AttachmentPayload>,
            replyToId: String?,
        ): MessageDto = DatabaseManager.withConnection { conn ->
            val now = Timestamp.valueOf(LocalDateTime.now(clock))

            val messageId = UUID.randomUUID().toString()
            conn.prepareStatement(
                """INSERT INTO ${Schema.Messages.TABLE}
               (${Schema.Messages.ID}, ${Schema.Messages.CONVERSATION_ID}, ${Schema.Messages.SENDER_PHONE}, ${Schema.Messages.TEXT}, ${Schema.Messages.REPLY_TO_ID}, ${Schema.Messages.CREATED_AT})
               VALUES (?, ?, ?, ?, ?, ?)"""
            ).use { stmt ->
                stmt.setString(1, messageId)
                stmt.setString(2, conversationId)
                stmt.setString(3, senderPhone)
                if (text != null) stmt.setString(4, text) else stmt.setNull(4, java.sql.Types.VARCHAR)
                if (replyToId != null) stmt.setString(5, replyToId) else stmt.setNull(5, java.sql.Types.VARCHAR)
                stmt.setTimestamp(6, now)
                stmt.executeUpdate()
            }

            conn.prepareStatement(
                """INSERT INTO ${Schema.MessageStatus.TABLE}
               (${Schema.MessageStatus.MESSAGE_ID}, ${Schema.MessageStatus.PHONE_NUMBER}, ${Schema.MessageStatus.STATUS})
               VALUES (?, ?, 'sent')"""
            ).use { stmt ->
                stmt.setString(1, messageId)
                stmt.setString(2, senderPhone)
                stmt.executeUpdate()
            }

            val attachmentDtos = attachments.map { attachment ->
                val attId = UUID.randomUUID().toString()
                conn.prepareStatement(
                    """INSERT INTO ${Schema.Attachments.TABLE}
                   (${Schema.Attachments.ID}, ${Schema.Attachments.MESSAGE_ID}, ${Schema.Attachments.TYPE}, ${Schema.Attachments.PAYLOAD})
                   VALUES (?, ?, ?, ?)"""
                ).use { stmt ->
                    stmt.setString(1, attId)
                    stmt.setString(2, messageId)
                    when (attachment) {
                        is AttachmentPayload.Location -> {
                            stmt.setString(3, "location")
                            stmt.setString(4, """{"latitude":${attachment.latitude},"longitude":${attachment.longitude}${attachment.name?.let { ""","name":\"$it\"""" } ?: ""}${attachment.address?.let { ""","address":\"$it\"""" } ?: ""}}""")
                        }
                        is AttachmentPayload.Contact -> {
                            stmt.setString(3, "contact")
                            stmt.setString(4, """{"phoneNumber":"${attachment.phoneNumber}","displayName":"${attachment.displayName}"}""")
                        }
                        is AttachmentPayload.Poll -> {
                            stmt.setString(3, "poll")
                            val optionsJson = attachment.options.joinToString(",") { """"$it"""" }
                            val votesJson = attachment.votes.entries.joinToString(",") { (k, v) -> """"$k":${v.joinToString(",")}""" }
                            stmt.setString(4, """{"question":"${attachment.question}","options":[$optionsJson],"isMultipleChoice":${attachment.isMultipleChoice},"votes":{$votesJson}}""")
                        }
                    }
                    stmt.executeUpdate()
                }

                AttachmentDto(
                    id = attId,
                    type = when (attachment) {
                        is AttachmentPayload.Location -> "location"
                        is AttachmentPayload.Contact -> "contact"
                        is AttachmentPayload.Poll -> "poll"
                    },
                    payload = attachment,
                )
            }

            MessageDto(
                id = messageId,
                conversationId = conversationId,
                senderPhone = senderPhone,
                text = text,
                attachments = attachmentDtos,
                replyToId = replyToId,
                createdAt = now.toInstant().toString(),
            )
        }

        override fun getMessages(conversationId: String, beforeId: String?, limit: Int): List<MessageDto> =
            DatabaseManager.withConnection { conn ->
                val beforeClause = if (beforeId != null) {
                    val beforeTime = conn.prepareStatement(
                        """SELECT ${Schema.Messages.CREATED_AT} FROM ${Schema.Messages.TABLE} WHERE ${Schema.Messages.ID} = ?"""
                    ).use { stmt ->
                        stmt.setString(1, beforeId)
                        stmt.executeQuery().use { rs -> if (rs.next()) rs.getTimestamp(1) else null }
                    }
                    if (beforeTime != null) "AND m.${Schema.Messages.CREATED_AT} < '${beforeTime.toInstant()}'" else ""
                } else ""

                val sql = """SELECT m.${Schema.Messages.ID}, m.${Schema.Messages.CONVERSATION_ID}, m.${Schema.Messages.SENDER_PHONE},
                                m.${Schema.Messages.TEXT}, m.${Schema.Messages.REPLY_TO_ID}, m.${Schema.Messages.CREATED_AT},
                                m.${Schema.Messages.EDITED_AT}, m.${Schema.Messages.DELETED_AT}
                         FROM ${Schema.Messages.TABLE} m
                         WHERE m.${Schema.Messages.CONVERSATION_ID} = ?
                           AND m.${Schema.Messages.DELETED_AT} IS NULL
                         $beforeClause
                         ORDER BY m.${Schema.Messages.CREATED_AT} DESC
                         LIMIT $limit"""

                conn.prepareStatement(sql).use { stmt ->
                    stmt.setString(1, conversationId)
                    stmt.executeQuery().use { rs ->
                        val messages = mutableListOf<MessageDto>()
                        while (rs.next()) {
                            val msgId = rs.getString(Schema.Messages.ID)
                            messages.add(
                                MessageDto(
                                    id = msgId,
                                    conversationId = rs.getString(Schema.Messages.CONVERSATION_ID),
                                    senderPhone = rs.getString(Schema.Messages.SENDER_PHONE),
                                    text = rs.getString(Schema.Messages.TEXT),
                                    replyToId = rs.getString(Schema.Messages.REPLY_TO_ID),
                                    createdAt = rs.getTimestamp(Schema.Messages.CREATED_AT).toInstant().toString(),
                                    editedAt = rs.getTimestamp(Schema.Messages.EDITED_AT)?.toInstant()?.toString(),
                                    attachments = getAttachments(conn, msgId),
                                )
                            )
                        }
                        messages.reversed()
                    }
                }
            }

        override fun markRead(conversationId: String, phone: String, lastReadMessageId: String) {
            val now = Timestamp.valueOf(LocalDateTime.now(clock))
            DatabaseManager.withConnection { conn ->
                conn.prepareStatement(
                    """UPDATE ${Schema.ConversationParticipants.TABLE}
                   SET ${Schema.ConversationParticipants.LAST_READ_AT} = ?
                   WHERE ${Schema.ConversationParticipants.CONVERSATION_ID} = ? AND ${Schema.ConversationParticipants.PHONE_NUMBER} = ?"""
                ).use { stmt ->
                    stmt.setTimestamp(1, now)
                    stmt.setString(2, conversationId)
                    stmt.setString(3, phone)
                    stmt.executeUpdate()
                }

                conn.prepareStatement(
                    """INSERT INTO ${Schema.MessageStatus.TABLE}
                   (${Schema.MessageStatus.MESSAGE_ID}, ${Schema.MessageStatus.PHONE_NUMBER}, ${Schema.MessageStatus.STATUS}, ${Schema.MessageStatus.READ_AT})
                   SELECT m.${Schema.Messages.ID}, ?, 'read', ?
                   FROM ${Schema.Messages.TABLE} m
                   WHERE m.${Schema.Messages.CONVERSATION_ID} = ?
                     AND m.${Schema.Messages.CREATED_AT} <= (SELECT ${Schema.Messages.CREATED_AT} FROM ${Schema.Messages.TABLE} WHERE ${Schema.Messages.ID} = ?)
                     AND m.${Schema.Messages.SENDER_PHONE} != ?
                   ON CONFLICT (${Schema.MessageStatus.MESSAGE_ID}, ${Schema.MessageStatus.PHONE_NUMBER})
                   DO UPDATE SET ${Schema.MessageStatus.STATUS} = 'read', ${Schema.MessageStatus.READ_AT} = ?"""
                ).use { stmt ->
                    stmt.setString(1, phone)
                    stmt.setTimestamp(2, now)
                    stmt.setString(3, conversationId)
                    stmt.setString(4, lastReadMessageId)
                    stmt.setString(5, phone)
                    stmt.setTimestamp(6, now)
                    stmt.executeUpdate()
                }
            }
        }

        override fun markDelivered(messageId: String, recipientPhone: String) {
            DatabaseManager.withConnection { conn ->
                conn.prepareStatement(
                    """INSERT INTO ${Schema.MessageStatus.TABLE}
                   (${Schema.MessageStatus.MESSAGE_ID}, ${Schema.MessageStatus.PHONE_NUMBER}, ${Schema.MessageStatus.STATUS})
                   VALUES (?, ?, 'delivered')
                   ON CONFLICT (${Schema.MessageStatus.MESSAGE_ID}, ${Schema.MessageStatus.PHONE_NUMBER})
                   DO UPDATE SET ${Schema.MessageStatus.STATUS} = 'delivered'
                   WHERE ${Schema.MessageStatus.TABLE}.${Schema.MessageStatus.STATUS} = 'sent'"""
                ).use { stmt ->
                    stmt.setString(1, messageId)
                    stmt.setString(2, recipientPhone)
                    stmt.executeUpdate()
                }
            }
        }

        override fun votePoll(attachmentId: String, phone: String, selectedOptions: List<Int>) {
            val now = Timestamp.valueOf(LocalDateTime.now(clock))
            DatabaseManager.withConnection { conn ->
                conn.prepareStatement(
                    """INSERT INTO ${Schema.PollVotes.TABLE}
                   (${Schema.PollVotes.ATTACHMENT_ID}, ${Schema.PollVotes.PHONE_NUMBER}, ${Schema.PollVotes.SELECTED_OPTIONS})
                   VALUES (?, ?, ?)
                   ON CONFLICT (${Schema.PollVotes.ATTACHMENT_ID}, ${Schema.PollVotes.PHONE_NUMBER})
                   DO UPDATE SET ${Schema.PollVotes.SELECTED_OPTIONS} = ?, ${Schema.PollVotes.VOTED_AT} = ?"""
                ).use { stmt ->
                    stmt.setString(1, attachmentId)
                    stmt.setString(2, phone)
                    val optionsJson = selectedOptions.joinToString(",")
                    stmt.setString(3, "[$optionsJson]")
                    stmt.setString(4, "[$optionsJson]")
                    stmt.setTimestamp(5, now)
                    stmt.executeUpdate()
                }
            }
        }

        override fun getPollResults(attachmentId: String): Map<String, List<Int>> = DatabaseManager.withConnection { conn ->
            conn.prepareStatement(
                """SELECT ${Schema.PollVotes.PHONE_NUMBER}, ${Schema.PollVotes.SELECTED_OPTIONS}
               FROM ${Schema.PollVotes.TABLE}
               WHERE ${Schema.PollVotes.ATTACHMENT_ID} = ?"""
            ).use { stmt ->
                stmt.setString(1, attachmentId)
                stmt.executeQuery().use { rs ->
                    val results = mutableMapOf<String, List<Int>>()
                    while (rs.next()) {
                        val phone = rs.getString(Schema.PollVotes.PHONE_NUMBER)
                        val optionsJson = rs.getString(Schema.PollVotes.SELECTED_OPTIONS)
                        val options = optionsJson.removeSurrounding("[", "]").split(",").filter { it.isNotBlank() }.map { it.trim().toInt() }
                        results[phone] = options
                    }
                    results
                }
            }
        }

        private fun getAttachments(conn: java.sql.Connection, messageId: String): List<AttachmentDto> {
            val list = mutableListOf<AttachmentDto>()
            conn.prepareStatement(
                """SELECT ${Schema.Attachments.ID}, ${Schema.Attachments.TYPE}, ${Schema.Attachments.PAYLOAD}
               FROM ${Schema.Attachments.TABLE}
               WHERE ${Schema.Attachments.MESSAGE_ID} = ?"""
            ).use { stmt ->
                stmt.setString(1, messageId)
                stmt.executeQuery().use { rs ->
                    while (rs.next()) {
                        val attId = rs.getString(Schema.Attachments.ID)
                        val type = rs.getString(Schema.Attachments.TYPE)
                        val payloadJson = rs.getString(Schema.Attachments.PAYLOAD)
                        val payload = parsePayload(type, payloadJson)
                        payload?.let { list.add(AttachmentDto(id = attId, type = type, payload = it)) }
                    }
                }
            }
            return list
        }

        private fun parsePayload(type: String, json: String): AttachmentPayload? {
            return try {
                val jsonObj = parseJson(json) ?: return null
                when (type) {
                    "location" -> AttachmentPayload.Location(
                        latitude = jsonObj["latitude"]?.toString()?.toDoubleOrNull() ?: 0.0,
                        longitude = jsonObj["longitude"]?.toString()?.toDoubleOrNull() ?: 0.0,
                        name = jsonObj["name"]?.toString(),
                        address = jsonObj["address"]?.toString(),
                    )
                    "contact" -> AttachmentPayload.Contact(
                        phoneNumber = jsonObj["phoneNumber"]?.toString() ?: "",
                        displayName = jsonObj["displayName"]?.toString() ?: "",
                    )
                    "poll" -> {
                        val optionsStr = jsonObj["options"]?.toString() ?: "[]"
                        val options = optionsStr.removeSurrounding("[", "]").split(",").filter { it.isNotBlank() }.map { it.trim().removeSurrounding("\"") }
                        AttachmentPayload.Poll(
                            question = jsonObj["question"]?.toString() ?: "",
                            options = options,
                            isMultipleChoice = jsonObj["isMultipleChoice"]?.toString()?.toBooleanStrictOrNull() ?: false,
                        )
                    }
                    else -> null
                }
            } catch (_: Exception) { null }
        }
    }
}

// Simple JSON parser for attachment payloads
// Uses string-based parsing to avoid a full JSONB parser dependency
@kotlin.Throws(Exception::class)
internal fun parseJson(json: String): Map<String, Any?>? {
    return try {
        val trimmed = json.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null
        val inner = trimmed.substring(1, trimmed.length - 1)
        val result = mutableMapOf<String, Any?>()

        var i = 0
        while (i < inner.length) {
            while (i < inner.length && inner[i].isWhitespace()) i++
            if (i >= inner.length) break

            if (inner[i] != '"') return null
            val keyEnd = inner.indexOf('"', i + 1)
            if (keyEnd == -1) return null
            val key = inner.substring(i + 1, keyEnd)
            i = keyEnd + 1

            while (i < inner.length && inner[i].isWhitespace()) i++
            if (i >= inner.length || inner[i] != ':') return null
            i++

            while (i < inner.length && inner[i].isWhitespace()) i++

            when {
                inner[i] == '"' -> {
                    val valueEnd = inner.indexOf('"', i + 1)
                    if (valueEnd == -1) return null
                    result[key] = inner.substring(i + 1, valueEnd)
                    i = valueEnd + 1
                }
                inner[i] == '{' || inner[i] == '[' -> {
                    val brace = inner[i]
                    val closeBrace = if (brace == '{') '}' else ']'
                    var depth = 0
                    var end = i
                    while (end < inner.length) {
                        if (inner[end] == brace) depth++
                        else if (inner[end] == closeBrace) { depth--; if (depth == 0) break }
                        end++
                    }
                    result[key] = inner.substring(i, end + 1)
                    i = end + 1
                }
                inner.startsWith("true", i) -> { result[key] = true; i += 4 }
                inner.startsWith("false", i) -> { result[key] = false; i += 5 }
                inner.startsWith("null", i) -> { result[key] = null; i += 4 }
                else -> {
                    val numEnd = (i until inner.length).takeWhile { inner[it].isDigit() || inner[it] == '.' || inner[it] == '-' }.count() + i
                    if (numEnd > i) {
                        val numStr = inner.substring(i, numEnd)
                        result[key] = if (numStr.contains('.')) numStr.toDoubleOrNull() ?: 0.0 else numStr.toLongOrNull() ?: 0L
                        i = numEnd
                    } else return null
                }
            }

            while (i < inner.length && inner[i].isWhitespace()) i++
            if (i < inner.length && inner[i] == ',') i++
        }

        result
    } catch (_: Exception) { null }
}

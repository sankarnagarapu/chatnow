package org.sankar.chatnow.chat

import org.sankar.chatnow.db.DatabaseManager
import org.sankar.chatnow.db.Schema
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

object ConversationStore {
    private val clock: Clock = Clock.systemUTC()
    private val fmt = DateTimeFormatter.ISO_INSTANT

    data class ConversationRow(
        val id: String,
        val type: String,
        val name: String?,
        val createdBy: String,
        val participants: List<String>,
        val lastMessage: org.sankar.chatnow.chat.MessageDto?,
        val unreadCount: Int,
        val createdAt: Timestamp,
        val updatedAt: Timestamp,
    )

    fun create(
        creatorPhone: String,
        type: String,
        name: String?,
        participantPhone: String,
    ): ConversationDto {
        val now = Timestamp.valueOf(LocalDateTime.now(clock))
        val id = DatabaseManager.withConnection { conn ->
            // Insert conversation
            val convId = UUID.randomUUID().toString()
            conn.prepareStatement(
                """INSERT INTO ${Schema.Conversations.TABLE}
                   (${Schema.Conversations.ID}, ${Schema.Conversations.TYPE}, ${Schema.Conversations.NAME}, ${Schema.Conversations.CREATED_BY}, ${Schema.Conversations.CREATED_AT}, ${Schema.Conversations.UPDATED_AT})
                   VALUES (?, ?, ?, ?, ?, ?)"""
            ).use { stmt ->
                stmt.setString(1, convId)
                stmt.setString(2, type)
                if (name != null) stmt.setString(3, name) else stmt.setNull(3, java.sql.Types.VARCHAR)
                stmt.setString(4, creatorPhone)
                stmt.setTimestamp(5, now)
                stmt.setTimestamp(6, now)
                stmt.executeUpdate()
            }

            // Add creator as admin
            conn.prepareStatement(
                """INSERT INTO ${Schema.ConversationParticipants.TABLE}
                   (${Schema.ConversationParticipants.CONVERSATION_ID}, ${Schema.ConversationParticipants.PHONE_NUMBER}, ${Schema.ConversationParticipants.ROLE}, ${Schema.ConversationParticipants.JOINED_AT})
                   VALUES (?, ?, 'admin', ?)"""
            ).use { stmt ->
                stmt.setString(1, convId)
                stmt.setString(2, creatorPhone)
                stmt.setTimestamp(3, now)
                stmt.executeUpdate()
            }

            // Add participant as member
            conn.prepareStatement(
                """INSERT INTO ${Schema.ConversationParticipants.TABLE}
                   (${Schema.ConversationParticipants.CONVERSATION_ID}, ${Schema.ConversationParticipants.PHONE_NUMBER}, ${Schema.ConversationParticipants.ROLE}, ${Schema.ConversationParticipants.JOINED_AT})
                   VALUES (?, ?, 'member', ?)"""
            ).use { stmt ->
                stmt.setString(1, convId)
                stmt.setString(2, participantPhone)
                stmt.setTimestamp(3, now)
                stmt.executeUpdate()
            }

            convId
        }

        return ConversationDto(
            id = id,
            type = type,
            name = name,
            participants = listOf(creatorPhone, participantPhone),
            createdAt = now.toInstant().toString(),
            updatedAt = now.toInstant().toString(),
        )
    }

    fun findByPhone(phone: String): List<ConversationDto> = DatabaseManager.withConnection { conn ->
        val conversations = mutableListOf<ConversationDto>()

        conn.prepareStatement(
            """SELECT c.${Schema.Conversations.ID}, c.${Schema.Conversations.TYPE}, c.${Schema.Conversations.NAME},
                      c.${Schema.Conversations.CREATED_AT}, c.${Schema.Conversations.UPDATED_AT}
               FROM ${Schema.Conversations.TABLE} c
               INNER JOIN ${Schema.ConversationParticipants.TABLE} cp
                   ON c.${Schema.Conversations.ID} = cp.${Schema.ConversationParticipants.CONVERSATION_ID}
               WHERE cp.${Schema.ConversationParticipants.PHONE_NUMBER} = ?
               ORDER BY c.${Schema.Conversations.UPDATED_AT} DESC"""
        ).use { stmt ->
            stmt.setString(1, phone)
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    val convId = rs.getString(Schema.Conversations.ID)

                    // Get participants
                    val participants = getParticipants(conn, convId)

                    // Get last message
                    val lastMessage = getLastMessage(conn, convId)

                    // Get unread count
                    val unreadCount = getUnreadCount(conn, convId, phone)

                    conversations.add(
                        ConversationDto(
                            id = convId,
                            type = rs.getString(Schema.Conversations.TYPE),
                            name = rs.getString(Schema.Conversations.NAME),
                            participants = participants,
                            lastMessage = lastMessage,
                            unreadCount = unreadCount,
                            createdAt = rs.getTimestamp(Schema.Conversations.CREATED_AT).toInstant().toString(),
                            updatedAt = rs.getTimestamp(Schema.Conversations.UPDATED_AT).toInstant().toString(),
                        )
                    )
                }
            }
        }

        conversations
    }

    fun findById(conversationId: String): ConversationDto? = DatabaseManager.withConnection { conn ->
        conn.prepareStatement(
            """SELECT ${Schema.Conversations.ID}, ${Schema.Conversations.TYPE}, ${Schema.Conversations.NAME},
                      ${Schema.Conversations.CREATED_AT}, ${Schema.Conversations.UPDATED_AT}
               FROM ${Schema.Conversations.TABLE}
               WHERE ${Schema.Conversations.ID} = ?"""
        ).use { stmt ->
            stmt.setString(1, conversationId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) {
                    val convId = rs.getString(Schema.Conversations.ID)
                    ConversationDto(
                        id = convId,
                        type = rs.getString(Schema.Conversations.TYPE),
                        name = rs.getString(Schema.Conversations.NAME),
                        participants = getParticipants(conn, convId),
                        createdAt = rs.getTimestamp(Schema.Conversations.CREATED_AT).toInstant().toString(),
                        updatedAt = rs.getTimestamp(Schema.Conversations.UPDATED_AT).toInstant().toString(),
                    )
                } else null
            }
        }
    }

    fun updateTimestamp(conversationId: String) {
        val now = Timestamp.valueOf(LocalDateTime.now(clock))
        DatabaseManager.withConnection { conn ->
            conn.prepareStatement(
                """UPDATE ${Schema.Conversations.TABLE}
                   SET ${Schema.Conversations.UPDATED_AT} = ?
                   WHERE ${Schema.Conversations.ID} = ?"""
            ).use { stmt ->
                stmt.setTimestamp(1, now)
                stmt.setString(2, conversationId)
                stmt.executeUpdate()
            }
        }
    }

    /** Get all participant phone numbers for a conversation. */
    fun getParticipantPhones(conversationId: String): List<String> = DatabaseManager.withConnection { conn ->
        conn.prepareStatement(
            """SELECT ${Schema.ConversationParticipants.PHONE_NUMBER}
               FROM ${Schema.ConversationParticipants.TABLE}
               WHERE ${Schema.ConversationParticipants.CONVERSATION_ID} = ?"""
        ).use { stmt ->
            stmt.setString(1, conversationId)
            stmt.executeQuery().use { rs ->
                val phones = mutableListOf<String>()
                while (rs.next()) phones.add(rs.getString(1))
                phones
            }
        }
    }

    fun getConversationTitle(conversationId: String, viewerPhone: String): String? = DatabaseManager.withConnection { conn ->
        conn.prepareStatement(
            """SELECT ${Schema.Conversations.NAME}, ${Schema.Conversations.TYPE}
               FROM ${Schema.Conversations.TABLE}
               WHERE ${Schema.Conversations.ID} = ?"""
        ).use { stmt ->
            stmt.setString(1, conversationId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) {
                    val name = rs.getString(Schema.Conversations.NAME)
                    val type = rs.getString(Schema.Conversations.TYPE)
                    if (type == "group") name
                    else {
                        // 1:1 chat — find the other participant's display name
                        val other = getParticipantPhones(conversationId).first { it != viewerPhone }
                        other
                    }
                } else null
            }
        }
    }

    fun getConversationDisplayName(conversationId: String, viewerPhone: String): String = DatabaseManager.withConnection { conn ->
        conn.prepareStatement(
            """SELECT ${Schema.Conversations.NAME}, ${Schema.Conversations.TYPE}
               FROM ${Schema.Conversations.TABLE}
               WHERE ${Schema.Conversations.ID} = ?"""
        ).use { stmt ->
            stmt.setString(1, conversationId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) {
                    val name = rs.getString(Schema.Conversations.NAME)
                    val type = rs.getString(Schema.Conversations.TYPE)
                    if (name != null) name
                    else {
                        val otherPhone = getParticipantPhones(conversationId).first { it != viewerPhone }
                        otherPhone
                    }
                } else "Unknown"
            }
        }
    }

    // ─── Private helpers ───────────────────────────────────────────────────

    private fun getParticipants(conn: java.sql.Connection, convId: String): List<String> {
        val list = mutableListOf<String>()
        conn.prepareStatement(
            """SELECT ${Schema.ConversationParticipants.PHONE_NUMBER}
               FROM ${Schema.ConversationParticipants.TABLE}
               WHERE ${Schema.ConversationParticipants.CONVERSATION_ID} = ?
               ORDER BY ${Schema.ConversationParticipants.JOINED_AT}"""
        ).use { stmt ->
            stmt.setString(1, convId)
            stmt.executeQuery().use { rs ->
                while (rs.next()) list.add(rs.getString(1))
            }
        }
        return list
    }

    private fun getLastMessage(conn: java.sql.Connection, convId: String): MessageDto? {
        return conn.prepareStatement(
            """SELECT ${Schema.Messages.ID}, ${Schema.Messages.SENDER_PHONE}, ${Schema.Messages.TEXT},
                      ${Schema.Messages.CREATED_AT}
               FROM ${Schema.Messages.TABLE}
               WHERE ${Schema.Messages.CONVERSATION_ID} = ? AND ${Schema.Messages.DELETED_AT} IS NULL
               ORDER BY ${Schema.Messages.CREATED_AT} DESC
               LIMIT 1"""
        ).use { stmt ->
            stmt.setString(1, convId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) MessageDto(
                    id = rs.getString(Schema.Messages.ID),
                    conversationId = convId,
                    senderPhone = rs.getString(Schema.Messages.SENDER_PHONE),
                    text = rs.getString(Schema.Messages.TEXT),
                    createdAt = rs.getTimestamp(Schema.Messages.CREATED_AT).toInstant().toString(),
                ) else null
            }
        }
    }

    private fun getUnreadCount(conn: java.sql.Connection, convId: String, phone: String): Int {
        // Get user's last_read_at for this conversation
        val lastReadAt = conn.prepareStatement(
            """SELECT ${Schema.ConversationParticipants.LAST_READ_AT}
               FROM ${Schema.ConversationParticipants.TABLE}
               WHERE ${Schema.ConversationParticipants.CONVERSATION_ID} = ? AND ${Schema.ConversationParticipants.PHONE_NUMBER} = ?"""
        ).use { stmt ->
            stmt.setString(1, convId)
            stmt.setString(2, phone)
            stmt.executeQuery().use { rs ->
                if (rs.next()) rs.getTimestamp(Schema.ConversationParticipants.LAST_READ_AT) else null
            }
        }

        return if (lastReadAt == null) 0 else conn.prepareStatement(
            """SELECT COUNT(*)
               FROM ${Schema.Messages.TABLE}
               WHERE ${Schema.Messages.CONVERSATION_ID} = ?
                 AND ${Schema.Messages.DELETED_AT} IS NULL
                 AND ${Schema.Messages.CREATED_AT} > ?"""
        ).use { stmt ->
            stmt.setString(1, convId)
            stmt.setTimestamp(2, lastReadAt)
            stmt.executeQuery().use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
        }
    }
}

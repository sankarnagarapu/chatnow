package org.sankar.chatnow.db

/**
 * Column name constants for the ChatNow database schema.
 *
 * The actual DDL is managed by Flyway migrations in
 * `server/src/main/resources/db/migration/`.
 */
object Schema {

    object Users {
        const val TABLE = "users"
        const val PHONE_NUMBER = "phone_number"
        const val TOTP_SECRET = "totp_secret"
        const val DISPLAY_NAME = "display_name"
        const val CREATED_AT = "created_at"
        const val UPDATED_AT = "updated_at"
    }

    object RefreshTokens {
        const val TABLE = "refresh_tokens"
        const val JTI = "jti"
        const val PHONE_NUMBER = "phone_number"
        const val EXPIRES_AT = "expires_at"
        const val CREATED_AT = "created_at"
    }

    object Conversations {
        const val TABLE = "conversations"
        const val ID = "id"
        const val TYPE = "type"
        const val NAME = "name"
        const val CREATED_BY = "created_by"
        const val CREATED_AT = "created_at"
        const val UPDATED_AT = "updated_at"
    }

    object ConversationParticipants {
        const val TABLE = "conversation_participants"
        const val CONVERSATION_ID = "conversation_id"
        const val PHONE_NUMBER = "phone_number"
        const val ROLE = "role"
        const val LAST_READ_AT = "last_read_at"
        const val JOINED_AT = "joined_at"
    }

    object Messages {
        const val TABLE = "messages"
        const val ID = "id"
        const val CONVERSATION_ID = "conversation_id"
        const val SENDER_PHONE = "sender_phone"
        const val TEXT = "text"
        const val REPLY_TO_ID = "reply_to_id"
        const val CREATED_AT = "created_at"
        const val EDITED_AT = "edited_at"
        const val DELETED_AT = "deleted_at"
    }

    object MessageStatus {
        const val TABLE = "message_status"
        const val MESSAGE_ID = "message_id"
        const val PHONE_NUMBER = "phone_number"
        const val STATUS = "status"
        const val READ_AT = "read_at"
    }

    object Attachments {
        const val TABLE = "attachments"
        const val ID = "id"
        const val MESSAGE_ID = "message_id"
        const val TYPE = "type"
        const val PAYLOAD = "payload"
        const val CREATED_AT = "created_at"
    }

    object PollVotes {
        const val TABLE = "poll_votes"
        const val ATTACHMENT_ID = "attachment_id"
        const val PHONE_NUMBER = "phone_number"
        const val SELECTED_OPTIONS = "selected_options"
        const val VOTED_AT = "voted_at"
    }
}


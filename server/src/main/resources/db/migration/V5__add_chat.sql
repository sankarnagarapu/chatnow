-- Conversations table (individual or group)
CREATE TABLE IF NOT EXISTS conversations (
    id          VARCHAR(36) PRIMARY KEY,
    type        VARCHAR(20) NOT NULL CHECK (type IN ('individual', 'group')),
    name        VARCHAR(100),
    created_by  VARCHAR(16) NOT NULL REFERENCES users(phone_number),
    created_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Conversation participants
CREATE TABLE IF NOT EXISTS conversation_participants (
    conversation_id  VARCHAR(36) NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    phone_number     VARCHAR(16) NOT NULL REFERENCES users(phone_number),
    role             VARCHAR(16) NOT NULL DEFAULT 'member' CHECK (role IN ('admin', 'member')),
    last_read_at     TIMESTAMP,
    joined_at        TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (conversation_id, phone_number)
);

CREATE INDEX IF NOT EXISTS idx_cp_phone ON conversation_participants(phone_number);

-- Messages
CREATE TABLE IF NOT EXISTS messages (
    id               VARCHAR(36) PRIMARY KEY,
    conversation_id  VARCHAR(36) NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    sender_phone     VARCHAR(16) NOT NULL REFERENCES users(phone_number),
    text             TEXT,
    reply_to_id      VARCHAR(36) REFERENCES messages(id),
    created_at       TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    edited_at        TIMESTAMP,
    deleted_at       TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_messages_conversation ON messages(conversation_id, created_at DESC);

-- Message delivery/read status
CREATE TABLE IF NOT EXISTS message_status (
    message_id   VARCHAR(36) NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
    phone_number VARCHAR(16) NOT NULL REFERENCES users(phone_number),
    status       VARCHAR(16) NOT NULL CHECK (status IN ('sent', 'delivered', 'read')),
    read_at      TIMESTAMP,
    PRIMARY KEY (message_id, phone_number)
);

CREATE INDEX IF NOT EXISTS idx_ms_phone_status ON message_status(phone_number, status);

-- Attachments (location, contact, poll)
CREATE TABLE IF NOT EXISTS attachments (
    id          VARCHAR(36) PRIMARY KEY,
    message_id  VARCHAR(36) NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
    type        VARCHAR(20) NOT NULL CHECK (type IN ('location', 'contact', 'poll')),
    payload     TEXT NOT NULL,
    created_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_attachments_message ON attachments(message_id);

-- Poll votes
CREATE TABLE IF NOT EXISTS poll_votes (
    attachment_id    VARCHAR(36) NOT NULL REFERENCES attachments(id) ON DELETE CASCADE,
    phone_number     VARCHAR(16) NOT NULL REFERENCES users(phone_number),
    selected_options TEXT NOT NULL,
    voted_at         TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (attachment_id, phone_number)
);

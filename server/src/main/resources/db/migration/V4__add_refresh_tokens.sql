-- Refresh token rotation table.
-- Each refresh token is jti-tracked so it can be consumed (single-use).
-- On refresh, the old token's jti is deleted and a new one is issued.
-- This prevents replay attacks: a stolen refresh token can only be used once.

CREATE TABLE IF NOT EXISTS refresh_tokens (
    jti             VARCHAR(64) PRIMARY KEY,
    phone_number    VARCHAR(16) NOT NULL REFERENCES users(phone_number) ON DELETE CASCADE,
    expires_at      TIMESTAMP NOT NULL,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_refresh_tokens_phone ON refresh_tokens (phone_number);
CREATE INDEX IF NOT EXISTS idx_refresh_tokens_expires ON refresh_tokens (expires_at);

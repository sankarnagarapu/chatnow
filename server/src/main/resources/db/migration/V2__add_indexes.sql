CREATE INDEX IF NOT EXISTS idx_otps_expires_at ON otps (expires_at);
CREATE INDEX IF NOT EXISTS idx_users_telegram_chat_id ON users (telegram_chat_id);

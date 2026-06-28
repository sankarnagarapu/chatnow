CREATE TABLE IF NOT EXISTS users (
    phone_number    VARCHAR(16) PRIMARY KEY,
    telegram_chat_id BIGINT,
    totp_secret     VARCHAR(64) NOT NULL,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS otps (
    phone_number    VARCHAR(16) PRIMARY KEY,
    otp             VARCHAR(6) NOT NULL,
    attempts        INT NOT NULL DEFAULT 0,
    expires_at      TIMESTAMP NOT NULL,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS pending_telegram_links (
    phone_number    VARCHAR(16) PRIMARY KEY,
    chat_id         BIGINT NOT NULL,
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

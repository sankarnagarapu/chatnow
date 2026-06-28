-- Remove Telegram integration — auth is now passwordless with direct TOTP.
-- The telegram_chat_id column and the otps / pending_telegram_links tables
-- are no longer needed.

ALTER TABLE users DROP COLUMN IF EXISTS telegram_chat_id;
DROP TABLE IF EXISTS otps;
DROP TABLE IF EXISTS pending_telegram_links;

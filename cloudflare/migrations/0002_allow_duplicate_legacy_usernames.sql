-- RTDB contains multiple distinct user records with the same username.
-- Keep the original identities intact; login resolution belongs in the Worker.
DROP INDEX IF EXISTS app_users_username_idx;
CREATE INDEX IF NOT EXISTS app_users_username_idx ON app_users(username COLLATE NOCASE);

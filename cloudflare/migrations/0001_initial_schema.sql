-- D1 foundation for the Firebase migration.
-- `migration_staging_records` preserves source RTDB records until every
-- feature has been imported and checked against the normalized tables.

CREATE TABLE IF NOT EXISTS migration_staging_records (
  path TEXT PRIMARY KEY,
  value_json TEXT NOT NULL CHECK (json_valid(value_json)),
  source_sha256 TEXT NOT NULL,
  imported_at INTEGER NOT NULL DEFAULT (unixepoch())
) STRICT;

CREATE TABLE IF NOT EXISTS app_users (
  user_key TEXT PRIMARY KEY,
  username TEXT NOT NULL,
  profile_json TEXT NOT NULL DEFAULT '{}' CHECK (json_valid(profile_json)),
  settings_json TEXT NOT NULL DEFAULT '{}' CHECK (json_valid(settings_json)),
  notification_json TEXT NOT NULL DEFAULT '{}' CHECK (json_valid(notification_json)),
  created_at INTEGER,
  updated_at INTEGER NOT NULL DEFAULT (unixepoch())
) STRICT;
CREATE UNIQUE INDEX IF NOT EXISTS app_users_username_idx ON app_users(username COLLATE NOCASE);

CREATE TABLE IF NOT EXISTS messenger_credentials (
  user_key TEXT PRIMARY KEY REFERENCES app_users(user_key) ON DELETE CASCADE,
  messenger_uid TEXT NOT NULL UNIQUE,
  password_salt TEXT,
  password_hash TEXT,
  hash_version INTEGER,
  updated_at INTEGER NOT NULL DEFAULT (unixepoch())
) STRICT;

CREATE TABLE IF NOT EXISTS user_devices (
  user_key TEXT NOT NULL REFERENCES app_users(user_key) ON DELETE CASCADE,
  device_key TEXT NOT NULL,
  provider TEXT NOT NULL,
  token TEXT NOT NULL,
  enabled INTEGER NOT NULL DEFAULT 1 CHECK (enabled IN (0, 1)),
  device_json TEXT NOT NULL DEFAULT '{}' CHECK (json_valid(device_json)),
  updated_at INTEGER NOT NULL DEFAULT (unixepoch()),
  PRIMARY KEY (user_key, device_key, provider)
) STRICT;
CREATE INDEX IF NOT EXISTS user_devices_provider_idx ON user_devices(provider, enabled);

CREATE TABLE IF NOT EXISTS chat_messages (
  message_id TEXT PRIMARY KEY,
  channel TEXT NOT NULL DEFAULT 'general',
  user_id TEXT,
  username TEXT,
  message_timestamp INTEGER NOT NULL,
  payload_json TEXT NOT NULL CHECK (json_valid(payload_json)),
  updated_at INTEGER NOT NULL DEFAULT (unixepoch())
) STRICT;
CREATE INDEX IF NOT EXISTS chat_messages_channel_time_idx ON chat_messages(channel, message_timestamp DESC, message_id DESC);
CREATE INDEX IF NOT EXISTS chat_messages_user_time_idx ON chat_messages(user_id, message_timestamp DESC);

CREATE TABLE IF NOT EXISTS message_reactions (
  message_id TEXT NOT NULL REFERENCES chat_messages(message_id) ON DELETE CASCADE,
  emoji TEXT NOT NULL,
  reactor_key TEXT NOT NULL,
  reactor_name TEXT,
  updated_at INTEGER NOT NULL DEFAULT (unixepoch()),
  PRIMARY KEY (message_id, emoji, reactor_key)
) STRICT;
CREATE INDEX IF NOT EXISTS message_reactions_reactor_idx ON message_reactions(reactor_key, message_id);

CREATE TABLE IF NOT EXISTS message_receipts (
  message_id TEXT NOT NULL REFERENCES chat_messages(message_id) ON DELETE CASCADE,
  user_key TEXT NOT NULL REFERENCES app_users(user_key) ON DELETE CASCADE,
  seen_at INTEGER NOT NULL,
  username TEXT,
  PRIMARY KEY (message_id, user_key)
) STRICT;
CREATE INDEX IF NOT EXISTS message_receipts_user_idx ON message_receipts(user_key, seen_at DESC);

CREATE TABLE IF NOT EXISTS activity_sessions (
  session_id TEXT PRIMARY KEY,
  user_key TEXT NOT NULL REFERENCES app_users(user_key) ON DELETE CASCADE,
  session_json TEXT NOT NULL CHECK (json_valid(session_json)),
  entered_at INTEGER,
  left_at INTEGER
) STRICT;
CREATE INDEX IF NOT EXISTS activity_sessions_user_idx ON activity_sessions(user_key, entered_at DESC);

CREATE TABLE IF NOT EXISTS calling_credentials (
  uid TEXT PRIMARY KEY,
  user_id TEXT NOT NULL UNIQUE COLLATE NOCASE,
  password_salt TEXT NOT NULL,
  password_hash TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
) STRICT;

CREATE TABLE IF NOT EXISTS calling_profiles (
  uid TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  email TEXT,
  photo_url TEXT,
  updated_at INTEGER NOT NULL DEFAULT (unixepoch())
) STRICT;

CREATE TABLE IF NOT EXISTS calling_devices (
  uid TEXT NOT NULL,
  device_key TEXT NOT NULL,
  device_json TEXT NOT NULL CHECK (json_valid(device_json)),
  updated_at INTEGER NOT NULL DEFAULT (unixepoch()),
  PRIMARY KEY (uid, device_key)
) STRICT;

CREATE TABLE IF NOT EXISTS calling_desktop_devices (
  device_key TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  device_id TEXT NOT NULL,
  secret_hash TEXT NOT NULL,
  updated_at INTEGER NOT NULL
) STRICT;

CREATE TABLE IF NOT EXISTS calling_calls (
  call_id TEXT PRIMARY KEY,
  caller_uid TEXT NOT NULL,
  recipient_uid TEXT NOT NULL,
  status TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  expires_at INTEGER,
  updated_at INTEGER NOT NULL,
  call_json TEXT NOT NULL CHECK (json_valid(call_json))
) STRICT;
CREATE INDEX IF NOT EXISTS calling_calls_caller_idx ON calling_calls(caller_uid, created_at DESC);
CREATE INDEX IF NOT EXISTS calling_calls_recipient_idx ON calling_calls(recipient_uid, created_at DESC);

CREATE TABLE IF NOT EXISTS active_call_users (
  uid TEXT PRIMARY KEY,
  call_id TEXT NOT NULL REFERENCES calling_calls(call_id) ON DELETE CASCADE,
  role TEXT NOT NULL CHECK (role IN ('caller', 'recipient'))
) STRICT;

CREATE TABLE IF NOT EXISTS calling_rate_limits (
  rate_key TEXT PRIMARY KEY,
  window_started_at INTEGER NOT NULL,
  attempt_count INTEGER NOT NULL
) STRICT;

CREATE TABLE IF NOT EXISTS native_link_codes (
  code_hash TEXT PRIMARY KEY,
  uid TEXT NOT NULL,
  expires_at INTEGER NOT NULL,
  claimed_at INTEGER
) STRICT;

CREATE TABLE IF NOT EXISTS private_channel_messages (
  storage_key TEXT NOT NULL,
  message_id TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  iv TEXT NOT NULL,
  ciphertext TEXT NOT NULL,
  PRIMARY KEY (storage_key, message_id)
) STRICT;
CREATE INDEX IF NOT EXISTS private_channel_messages_cursor_idx
  ON private_channel_messages(storage_key, created_at, message_id);

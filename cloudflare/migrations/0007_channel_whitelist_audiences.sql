-- Split each channel into a whitelist audience and an open audience.
-- Existing messages remain in the main audience for backwards compatibility.
ALTER TABLE chat_messages
  ADD COLUMN audience TEXT NOT NULL DEFAULT 'main'
  CHECK (audience IN ('main', 'open'));

CREATE TABLE channel_whitelist_settings (
  channel TEXT PRIMARY KEY,
  enabled INTEGER NOT NULL DEFAULT 0 CHECK (enabled IN (0, 1)),
  updated_by TEXT,
  updated_at INTEGER NOT NULL DEFAULT (unixepoch())
) STRICT;

CREATE TABLE channel_whitelist_members (
  channel TEXT NOT NULL,
  username TEXT NOT NULL,
  normalized_username TEXT NOT NULL,
  user_key TEXT,
  registered INTEGER NOT NULL DEFAULT 0 CHECK (registered IN (0, 1)),
  added_by TEXT,
  created_at INTEGER NOT NULL DEFAULT (unixepoch()),
  PRIMARY KEY (channel, normalized_username)
) STRICT;

CREATE INDEX idx_chat_messages_channel_audience_time
  ON chat_messages(channel, audience, message_timestamp, message_id);

CREATE INDEX idx_channel_whitelist_members_user
  ON channel_whitelist_members(channel, user_key);

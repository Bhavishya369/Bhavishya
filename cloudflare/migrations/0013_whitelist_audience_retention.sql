-- Older releases created these tables lazily on first use. Ensure they exist before copying.
CREATE TABLE IF NOT EXISTS retention_check_gate (channel TEXT PRIMARY KEY, checked_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS message_retention (channel TEXT PRIMARY KEY, settings TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS retention_cursor (channel TEXT PRIMARY KEY, ts INTEGER NOT NULL, id TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS message_stars (channel TEXT NOT NULL, message_id TEXT NOT NULL, user_key TEXT NOT NULL, PRIMARY KEY(channel,message_id,user_key));

-- Give retention policy, cleanup cursors, cooldowns and stars independent main/open scopes.
-- Preserve existing channel-wide settings in both audiences so enabling this migration
-- does not silently disable a previously configured retention policy.
CREATE TABLE retention_check_gate_audience (
  channel TEXT NOT NULL,
  audience TEXT NOT NULL CHECK (audience IN ('main','open')),
  checked_at INTEGER NOT NULL,
  PRIMARY KEY (channel,audience)
) STRICT;
CREATE TABLE message_retention_audience (
  channel TEXT NOT NULL,
  audience TEXT NOT NULL CHECK (audience IN ('main','open')),
  settings TEXT NOT NULL CHECK (json_valid(settings)),
  PRIMARY KEY (channel,audience)
) STRICT;
CREATE TABLE retention_cursor_audience (
  channel TEXT NOT NULL,
  audience TEXT NOT NULL CHECK (audience IN ('main','open')),
  ts INTEGER NOT NULL,
  id TEXT NOT NULL,
  PRIMARY KEY (channel,audience)
) STRICT;
CREATE TABLE message_stars_audience (
  channel TEXT NOT NULL,
  audience TEXT NOT NULL CHECK (audience IN ('main','open')),
  message_id TEXT NOT NULL,
  user_key TEXT NOT NULL,
  PRIMARY KEY (channel,audience,message_id,user_key)
) STRICT;
INSERT INTO message_retention_audience(channel,audience,settings)
SELECT channel,'main',settings FROM message_retention
UNION ALL SELECT channel,'open',settings FROM message_retention;
INSERT INTO retention_check_gate_audience(channel,audience,checked_at)
SELECT channel,'main',checked_at FROM retention_check_gate
UNION ALL SELECT channel,'open',checked_at FROM retention_check_gate;
INSERT INTO retention_cursor_audience(channel,audience,ts,id)
SELECT channel,'main',ts,id FROM retention_cursor
UNION ALL SELECT channel,'open',ts,id FROM retention_cursor;
INSERT OR IGNORE INTO message_stars_audience(channel,audience,message_id,user_key)
SELECT s.channel,COALESCE(m.audience,'main'),s.message_id,s.user_key
FROM message_stars s LEFT JOIN chat_messages m ON m.message_id=s.message_id;
CREATE INDEX idx_message_stars_audience_user
  ON message_stars_audience(channel,audience,user_key,message_id);

CREATE TABLE IF NOT EXISTS private_channel_rooms (
  channel_id TEXT PRIMARY KEY,
  email TEXT,
  password_salt TEXT,
  password_verifier TEXT,
  password_wrapped_key TEXT,
  recovery_key TEXT,
  updated_at INTEGER NOT NULL DEFAULT (unixepoch())
) STRICT;

CREATE TABLE IF NOT EXISTS calling_signals (
  call_id TEXT NOT NULL,
  signal_id TEXT NOT NULL,
  from_uid TEXT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('offer','answer','candidate')),
  payload_json TEXT NOT NULL CHECK (json_valid(payload_json)),
  created_at INTEGER NOT NULL,
  PRIMARY KEY (call_id, signal_id)
) STRICT;
CREATE INDEX IF NOT EXISTS calling_signals_cursor_idx ON calling_signals(call_id, created_at, signal_id);

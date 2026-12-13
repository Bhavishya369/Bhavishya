-- Store only hashes of opaque Worker-issued sessions. The user's sign-in form
-- and password verification flow remain separate from this session transport.
CREATE TABLE IF NOT EXISTS worker_sessions (
  token_sha256 TEXT PRIMARY KEY CHECK (length(token_sha256) = 64),
  identity_type TEXT NOT NULL CHECK (identity_type IN ('messenger', 'caller')),
  identity_key TEXT NOT NULL,
  claims_json TEXT NOT NULL DEFAULT '{}' CHECK (json_valid(claims_json)),
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL,
  revoked_at INTEGER,
  last_seen_at INTEGER
) STRICT;
CREATE INDEX IF NOT EXISTS worker_sessions_identity_idx
  ON worker_sessions(identity_type, identity_key, expires_at DESC);
CREATE INDEX IF NOT EXISTS worker_sessions_expiry_idx
  ON worker_sessions(expires_at);

-- Store a one-way bucket key rather than raw usernames or IP addresses.
CREATE TABLE IF NOT EXISTS auth_login_limits (
  bucket_sha256 TEXT PRIMARY KEY CHECK (length(bucket_sha256) = 64),
  window_started_at INTEGER NOT NULL,
  attempt_count INTEGER NOT NULL CHECK (attempt_count >= 0),
  expires_at INTEGER NOT NULL
) STRICT;
CREATE INDEX IF NOT EXISTS auth_login_limits_expiry_idx
  ON auth_login_limits(expires_at);

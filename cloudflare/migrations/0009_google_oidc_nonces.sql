CREATE TABLE IF NOT EXISTS google_auth_nonces (
  nonce_sha256 TEXT PRIMARY KEY,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL
) STRICT;

CREATE INDEX IF NOT EXISTS google_auth_nonces_expiry_idx
  ON google_auth_nonces(expires_at);

CREATE TABLE IF NOT EXISTS calling_google_identities (
  google_subject TEXT PRIMARY KEY,
  calling_uid TEXT NOT NULL UNIQUE,
  created_at INTEGER NOT NULL
) STRICT;

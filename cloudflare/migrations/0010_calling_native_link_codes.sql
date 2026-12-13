CREATE TABLE IF NOT EXISTS calling_native_link_codes (
  uid TEXT PRIMARY KEY,
  code TEXT NOT NULL,
  code_sha256 TEXT NOT NULL UNIQUE,
  created_at INTEGER NOT NULL,
  expires_at INTEGER NOT NULL
) STRICT;

CREATE INDEX IF NOT EXISTS calling_native_link_codes_expiry_idx
  ON calling_native_link_codes(expires_at);

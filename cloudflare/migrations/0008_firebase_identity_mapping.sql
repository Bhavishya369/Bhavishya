CREATE TABLE IF NOT EXISTS firebase_auth_identities (
  firebase_uid TEXT NOT NULL,
  provider TEXT NOT NULL,
  provider_subject TEXT NOT NULL,
  created_at INTEGER NOT NULL DEFAULT (unixepoch()),
  PRIMARY KEY (firebase_uid, provider),
  UNIQUE (provider, provider_subject)
) STRICT;

CREATE INDEX IF NOT EXISTS firebase_auth_provider_subject_idx
  ON firebase_auth_identities(provider, provider_subject);

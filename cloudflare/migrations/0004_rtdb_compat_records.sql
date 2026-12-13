-- Compatibility document layer used while feature-specific routes are ported.
-- The Worker is the only runtime interface; browsers never receive D1 access.
CREATE TABLE IF NOT EXISTS rtdb_records (
  path TEXT PRIMARY KEY,
  value_json TEXT NOT NULL CHECK (json_valid(value_json)),
  revision INTEGER NOT NULL DEFAULT 1 CHECK (revision > 0),
  updated_at INTEGER NOT NULL DEFAULT (unixepoch())
) STRICT;
CREATE INDEX IF NOT EXISTS rtdb_records_path_prefix_idx ON rtdb_records(path);

INSERT OR IGNORE INTO rtdb_records (path, value_json, revision, updated_at)
SELECT path, value_json, 1, imported_at FROM migration_staging_records;

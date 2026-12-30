CREATE TABLE IF NOT EXISTS messenger_ad_limit_reset (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  revision INTEGER NOT NULL DEFAULT 0
);

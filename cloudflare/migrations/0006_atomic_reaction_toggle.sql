-- Keep reactions whose toggle state is updated atomically in one D1 upsert.
ALTER TABLE message_reactions
  ADD COLUMN is_active INTEGER NOT NULL DEFAULT 1 CHECK (is_active IN (0, 1));

CREATE INDEX IF NOT EXISTS message_reactions_active_idx
  ON message_reactions(message_id, is_active, emoji);

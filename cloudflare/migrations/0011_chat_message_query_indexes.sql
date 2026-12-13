CREATE INDEX IF NOT EXISTS chat_messages_channel_key_idx
  ON chat_messages(channel, message_id);

CREATE INDEX IF NOT EXISTS chat_messages_timestamp_key_idx
  ON chat_messages(message_timestamp, message_id);

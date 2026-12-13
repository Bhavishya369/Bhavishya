-- The first import used each payload's `id` field rather than its Firebase
-- child key. No clients use these staging tables yet; rebuild from staging with
-- the Firebase key so edits, deletes, receipts, and reactions address messages.
DELETE FROM message_receipts;
DELETE FROM message_reactions;
DELETE FROM chat_messages;

-- Legacy plaintext chat storage has no retained messages (verified row count: 0).
-- The app now uses castdoo_chat_ephemeral_messages for ciphertext-only delivery.
drop table if exists public.direct_messages;

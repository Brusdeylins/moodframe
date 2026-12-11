-- Migration V035: the Gemini parameters the order of a chat entry sent (Google Search, image search, transparent
-- background as 0/1, thinking level), each null if the order did not send it or the model takes none; null for every
-- entry from before.

ALTER TABLE chat_entries ADD COLUMN google_search INTEGER;
ALTER TABLE chat_entries ADD COLUMN image_search INTEGER;
ALTER TABLE chat_entries ADD COLUMN transparent_background INTEGER;
ALTER TABLE chat_entries ADD COLUMN thinking_level TEXT;

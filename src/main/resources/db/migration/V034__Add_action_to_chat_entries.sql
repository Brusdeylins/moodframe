-- Migration V034: the action of the full view a chat entry was made by ("Cut out" CUT_OUT, "Upscale" UPSCALE of Nano
-- Banana 3), its target resolution and the file of its source image, so "Reuse" builds the action again; null for
-- every generation.

ALTER TABLE chat_entries ADD COLUMN action TEXT;
ALTER TABLE chat_entries ADD COLUMN action_target TEXT;
ALTER TABLE chat_entries ADD COLUMN action_source TEXT;

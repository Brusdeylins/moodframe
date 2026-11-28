-- Migration V033: the prompt instruction of a saved image, what the image model does with it (e.g. "Show the lettering
-- in white on a dark background"); added to the prompt for the image it belongs to, null for none.

ALTER TABLE saved_images ADD COLUMN instruction TEXT;

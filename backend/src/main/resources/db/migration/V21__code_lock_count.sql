-- How many times code entry was closed since a code was last accepted: each lock lasts twice the one before.
ALTER TABLE user_code ADD COLUMN locks INTEGER NOT NULL DEFAULT 0 CHECK (locks >= 0);

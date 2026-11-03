-- A submission's entry also records the request's title and details, and they are hashed with it.
-- Entries written before keep their hash: the canonical form adds the two only to entries that have either of them.
ALTER TABLE audit_entry ADD COLUMN title TEXT, ADD COLUMN details TEXT;

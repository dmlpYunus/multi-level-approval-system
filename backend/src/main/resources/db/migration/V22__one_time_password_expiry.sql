-- When a one-time password stops working; null for one that never does, the first admin's among them.
-- A one-time password issued before this migration is null too, and does not expire until it is reset: SQL cannot tell
-- the first admin's, which has no end, from one an admin gave, and the lifetime is the installation's to set
-- (ONE_TIME_PASSWORD_LIFETIME). An admin who wants one to end resets it.
ALTER TABLE app_user ADD COLUMN one_time_password_expires_at TIMESTAMPTZ;

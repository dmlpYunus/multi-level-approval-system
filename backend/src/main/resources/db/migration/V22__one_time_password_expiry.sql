-- When a one-time password stops working; null for one that never does, the first admin's among them.
ALTER TABLE app_user ADD COLUMN one_time_password_expires_at TIMESTAMPTZ;

-- BCrypt hashes. A user without a password cannot log in.
ALTER TABLE app_user ADD COLUMN password_hash TEXT;

-- One-time code secrets, sealed with ENCRYPTION_KEY. A code without linked_at waits for its first code (setup).
CREATE TABLE user_code (
    user_id      UUID        PRIMARY KEY REFERENCES app_user (id),
    secret       TEXT        NOT NULL,
    linked_at    TIMESTAMPTZ,
    last_step    BIGINT,
    failures     INTEGER     NOT NULL DEFAULT 0 CHECK (failures >= 0),
    locked_until TIMESTAMPTZ
);
-- A person who must choose a password at the next login, and the moment their earlier tokens stopped counting.
ALTER TABLE app_user ADD COLUMN password_change_required BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN credentials_changed_at TIMESTAMPTZ;

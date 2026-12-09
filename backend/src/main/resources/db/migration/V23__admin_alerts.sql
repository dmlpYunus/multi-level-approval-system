-- The other admins are told of an admin's change that asks for the admin's one-time code. Such an alert is about no
-- request: it keeps who made the change, which change it was, and what it was made to, by its kind (user, system or
-- level) and by the name the text gives it (a user's or a system's name, a level's number), and never a secret. A
-- message keeps the facts of a request or those of a change, as its kind says, and not both.
ALTER TABLE notification_message
    ALTER COLUMN request_id DROP NOT NULL,
    ALTER COLUMN request_type DROP NOT NULL,
    ALTER COLUMN request_title DROP NOT NULL,
    ALTER COLUMN deadline DROP NOT NULL,
    ADD COLUMN actor_name TEXT,
    ADD COLUMN action TEXT,
    ADD COLUMN target_type TEXT,
    ADD COLUMN target_name TEXT,
    ADD CONSTRAINT notification_message_about CHECK (
        (kind = 'ADMIN_ACTION'
            AND actor_name IS NOT NULL AND action IS NOT NULL AND target_type IS NOT NULL AND target_name IS NOT NULL
            AND request_id IS NULL AND request_type IS NULL AND request_title IS NULL AND deadline IS NULL)
        OR (kind <> 'ADMIN_ACTION'
            AND request_id IS NOT NULL AND request_type IS NOT NULL AND request_title IS NOT NULL
            AND deadline IS NOT NULL
            AND actor_name IS NULL AND action IS NULL AND target_type IS NULL AND target_name IS NULL));

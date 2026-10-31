-- When a user joined; approvers see it next to a request ("since March 2024").
ALTER TABLE app_user ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT now();

-- People who use the system. Approvers have an approval level; nobody else does.

CREATE TABLE app_user (
    id             UUID    PRIMARY KEY,
    username       TEXT    NOT NULL UNIQUE,
    display_name   TEXT    NOT NULL,
    email          TEXT    NOT NULL,
    phone_number   TEXT    NOT NULL,
    role           TEXT    NOT NULL,
    approval_level INTEGER CHECK (approval_level >= 1),
    active         BOOLEAN NOT NULL,
    CHECK ((role = 'APPROVER') = (approval_level IS NOT NULL))
);

CREATE INDEX app_user_active_approvers_idx ON app_user (approval_level) WHERE active AND approval_level IS NOT NULL;

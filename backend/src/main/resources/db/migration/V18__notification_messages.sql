-- One message for each person and channel. The facts are kept, not the text: the text is written when it is sent,
-- in the installation's language, and when a test box shows it, in the screen's.
CREATE TABLE notification_message (
    id              UUID PRIMARY KEY,
    event_key       TEXT        NOT NULL,
    kind            TEXT        NOT NULL,
    channel         TEXT        NOT NULL,
    recipient_id    UUID        NOT NULL,
    recipient_name  TEXT        NOT NULL,
    address         TEXT        NOT NULL,
    request_id      UUID        NOT NULL,
    request_type    TEXT        NOT NULL,
    request_title   TEXT        NOT NULL,
    deadline        TIMESTAMPTZ NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL,
    delivery        TEXT        NOT NULL,
    attempts        INT         NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ,
    give_up_at      TIMESTAMPTZ NOT NULL,
    sent_at         TIMESTAMPTZ,
    last_error      TEXT,
    read_at         TIMESTAMPTZ,
    UNIQUE (event_key, recipient_id, channel)
);
CREATE INDEX notification_message_due ON notification_message (channel, next_attempt_at) WHERE delivery = 'WAITING';
CREATE INDEX notification_message_box ON notification_message (recipient_id, channel, created_at DESC);

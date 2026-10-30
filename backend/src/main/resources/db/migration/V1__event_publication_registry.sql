-- Spring Modulith event publication registry (transactional outbox).
-- Mirrors the JPA entities DefaultJpaEventPublication and ArchivedJpaEventPublication.

CREATE TABLE event_publication (
    id                     UUID        PRIMARY KEY,
    listener_id            TEXT        NOT NULL,
    event_type             TEXT        NOT NULL,
    serialized_event       TEXT        NOT NULL,
    publication_date       TIMESTAMPTZ NOT NULL,
    completion_date        TIMESTAMPTZ,
    last_resubmission_date TIMESTAMPTZ,
    completion_attempts    INTEGER     NOT NULL DEFAULT 0,
    status                 TEXT
);

CREATE INDEX event_publication_completion_date_idx ON event_publication (completion_date);

CREATE TABLE event_publication_archive (
    id                     UUID        PRIMARY KEY,
    listener_id            TEXT        NOT NULL,
    event_type             TEXT        NOT NULL,
    serialized_event       TEXT        NOT NULL,
    publication_date       TIMESTAMPTZ NOT NULL,
    completion_date        TIMESTAMPTZ,
    last_resubmission_date TIMESTAMPTZ,
    completion_attempts    INTEGER     NOT NULL DEFAULT 0,
    status                 TEXT
);

-- Which connected system sent which request, under the system's own id. The fingerprint tells a retry with the
-- same content from another request that reuses the id.
CREATE TABLE system_request (
    request_id   UUID        PRIMARY KEY,
    system_id    UUID        NOT NULL REFERENCES connected_system (id),
    external_id  TEXT        NOT NULL,
    requester_id UUID        NOT NULL,
    fingerprint  TEXT        NOT NULL CHECK (fingerprint ~ '^[0-9a-f]{64}$'),
    created_at   TIMESTAMPTZ NOT NULL,
    UNIQUE (system_id, external_id)
);

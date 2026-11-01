-- The audit trail: one entry per thing the approval engine did, in order. Each entry stores the hash of the
-- one before it, so changing, removing or reordering an entry breaks the chain. See the audit module.

CREATE TABLE audit_entry (
    seq                 BIGINT      PRIMARY KEY CHECK (seq > 0),
    -- what the entry records, so that an event read twice is recorded once
    event_key           TEXT        NOT NULL UNIQUE,
    occurred_at         TIMESTAMPTZ NOT NULL,
    recorded_at         TIMESTAMPTZ NOT NULL,
    action              TEXT        NOT NULL,
    request_id          UUID        NOT NULL,
    subject_type        TEXT        NOT NULL,
    subject_id          TEXT        NOT NULL,
    -- who acted; null when the engine did (quorum reached, deadline passed)
    actor_id            UUID,
    level               INTEGER,
    required_approvals  INTEGER,
    eligible_approvers  INTEGER,
    deadline            TIMESTAMPTZ,
    verdict             TEXT,
    reason              TEXT,
    bypass              BOOLEAN     NOT NULL,
    -- no two entries may follow the same one
    previous_hash       TEXT        NOT NULL UNIQUE CHECK (previous_hash ~ '^[0-9a-f]{64}$'),
    hash                TEXT        NOT NULL UNIQUE CHECK (hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX audit_entry_request_idx ON audit_entry (request_id, seq);

-- Entries are never changed or removed. Whoever turns this off is still caught by the hash chain.
CREATE FUNCTION audit_entry_refuse_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'audit_entry is append-only';
END;
$$;

CREATE TRIGGER audit_entry_append_only
    BEFORE UPDATE OR DELETE ON audit_entry
    FOR EACH ROW EXECUTE FUNCTION audit_entry_refuse_change();

CREATE TRIGGER audit_entry_no_truncate
    BEFORE TRUNCATE ON audit_entry
    FOR EACH STATEMENT EXECUTE FUNCTION audit_entry_refuse_change();

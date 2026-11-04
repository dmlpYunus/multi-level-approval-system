-- Systems that send requests to the gate over HTTP. Only the SHA-256 hash of a system's key is kept; its
-- webhook signing secret is encrypted with ENCRYPTION_KEY.
CREATE TABLE connected_system (
    id             UUID        PRIMARY KEY,
    name           TEXT        NOT NULL,
    request_type   TEXT        NOT NULL,
    code           TEXT        NOT NULL UNIQUE CHECK (code ~ '^[a-z][a-z0-9-]{1,39}$' AND code <> 'trade-order'),
    webhook_url    TEXT,
    key_hash       TEXT        NOT NULL UNIQUE CHECK (key_hash ~ '^[0-9a-f]{64}$'),
    webhook_secret TEXT        NOT NULL,
    active         BOOLEAN     NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL
);

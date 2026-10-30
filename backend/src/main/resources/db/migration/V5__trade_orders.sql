-- Trading demo: orders, and the smallest amount of each severity level.

CREATE TABLE trade_order (
    id                  UUID          PRIMARY KEY,
    trader_id           UUID          NOT NULL,
    symbol              TEXT          NOT NULL,
    side                TEXT          NOT NULL,
    quantity            INTEGER       NOT NULL CHECK (quantity > 0),
    price               NUMERIC(18,2) NOT NULL CHECK (price > 0),
    amount              NUMERIC(18,2) NOT NULL CHECK (amount > 0),
    level               INTEGER       NOT NULL CHECK (level >= 0),
    approval_request_id UUID,
    status              TEXT          NOT NULL,
    created_at          TIMESTAMPTZ   NOT NULL,
    version             BIGINT        NOT NULL
);

CREATE INDEX trade_order_trader_idx ON trade_order (trader_id, created_at DESC);

CREATE TABLE trading_level_threshold (
    level      INTEGER       PRIMARY KEY CHECK (level >= 0),
    min_amount NUMERIC(18,2) NOT NULL CHECK (min_amount >= 0),
    CHECK (level > 0 OR min_amount = 0)
);

-- See docs/business-rules.md section 10. The amounts are placeholders to be tuned.
INSERT INTO trading_level_threshold (level, min_amount) VALUES
    (0, 0),
    (1, 1000),
    (2, 10000),
    (3, 50000),
    (4, 250000),
    (5, 1000000);

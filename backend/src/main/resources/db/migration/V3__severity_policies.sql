-- One policy per severity level. The levels that exist are the rows of this table.

CREATE TABLE severity_policy (
    level             INTEGER     PRIMARY KEY CHECK (level >= 0),
    name              TEXT        NOT NULL,
    quorum_rule       TEXT        NOT NULL,
    quorum_rule_count INTEGER,
    timeout_seconds   BIGINT      NOT NULL,
    otp_required      BOOLEAN     NOT NULL,
    sms_enabled       BOOLEAN     NOT NULL,
    CHECK (level > 0 OR quorum_rule = 'AUTO'),
    CHECK ((quorum_rule = 'COUNT') = (quorum_rule_count IS NOT NULL))
);

-- Trading demo defaults, see docs/business-rules.md section 10.
INSERT INTO severity_policy (level, name, quorum_rule, quorum_rule_count, timeout_seconds, otp_required, sms_enabled) VALUES
    (0, 'Auto',     'AUTO',     NULL, 0,    FALSE, FALSE),
    (1, 'Low',      'COUNT',    1,    3600, FALSE, FALSE),
    (2, 'Moderate', 'COUNT',    1,    2700, FALSE, FALSE),
    (3, 'Medium',   'COUNT',    2,    1800, FALSE, FALSE),
    (4, 'High',     'MAJORITY', NULL, 900,  TRUE,  TRUE),
    (5, 'Critical', 'ALL',      NULL, 600,  TRUE,  TRUE);

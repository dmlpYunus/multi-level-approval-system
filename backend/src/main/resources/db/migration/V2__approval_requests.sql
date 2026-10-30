-- Approval engine: requests, their eligible approvers (snapshotted at submission) and decisions.

CREATE TABLE approval_request (
    id                 UUID        PRIMARY KEY,
    subject_type       TEXT        NOT NULL,
    subject_id         TEXT        NOT NULL,
    level              INTEGER     NOT NULL CHECK (level >= 0),
    requester_id       UUID        NOT NULL,
    -- policy snapshot
    quorum_rule        TEXT        NOT NULL,
    quorum_rule_count  INTEGER,
    timeout_seconds    BIGINT      NOT NULL,
    otp_required       BOOLEAN     NOT NULL,
    sms_enabled        BOOLEAN     NOT NULL,
    -- quorum resolved against the eligible approvers
    quorum_eligible    INTEGER     NOT NULL,
    quorum_required    INTEGER     NOT NULL,
    quorum_automatic   BOOLEAN     NOT NULL,
    quorum_reduced     BOOLEAN     NOT NULL,
    submitted_at       TIMESTAMPTZ NOT NULL,
    deadline           TIMESTAMPTZ NOT NULL,
    status             TEXT        NOT NULL,
    version            BIGINT      NOT NULL
);

CREATE INDEX approval_request_pending_deadline_idx ON approval_request (deadline) WHERE status = 'PENDING_APPROVAL';
CREATE INDEX approval_request_subject_idx ON approval_request (subject_type, subject_id);

CREATE TABLE approval_eligible_approver (
    request_id  UUID NOT NULL REFERENCES approval_request (id) ON DELETE CASCADE,
    approver_id UUID NOT NULL,
    PRIMARY KEY (request_id, approver_id)
);

CREATE TABLE approval_decision (
    request_id  UUID        NOT NULL REFERENCES approval_request (id) ON DELETE CASCADE,
    approver_id UUID        NOT NULL,
    verdict     TEXT        NOT NULL,
    decided_at  TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (request_id, approver_id)
);

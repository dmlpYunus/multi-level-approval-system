-- The lists of requests and the reminder job read by indexes, and a completed event publication is not kept.

-- A requester's requests: the pending ones, and the others the latest submitted first
CREATE INDEX approval_request_requester_idx ON approval_request (requester_id, submitted_at DESC);

-- An admin's list of the requests with a status other than pending, the latest submitted first; the pending ones are
-- read by approval_request_pending_deadline_idx, the closest deadline first
CREATE INDEX approval_request_status_idx ON approval_request (status, submitted_at DESC);

-- What an approver decided since a moment
CREATE INDEX approval_decision_approver_idx ON approval_decision (approver_id, decided_at);

-- The pending requests that may still be reminded: the reminder job reads those before their deadline
CREATE INDEX approval_request_reminder_idx ON approval_request (deadline)
    WHERE status = 'PENDING_APPROVAL' AND second_reminded_at IS NULL;

-- A publication is deleted once its listener has it (spring.modulith.events.completion-mode: delete). These are the
-- ones kept until now. What is on its way, failed, or was given up on stays.
DELETE FROM event_publication WHERE completion_date IS NOT NULL AND status = 'COMPLETED';

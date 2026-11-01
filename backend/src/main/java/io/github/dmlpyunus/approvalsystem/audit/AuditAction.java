package io.github.dmlpyunus.approvalsystem.audit;

/** What an audit entry records: one per event of the approval engine. */
public enum AuditAction {

	/** Someone asked for approval. */
	SUBMITTED,

	/** An eligible approver approved or rejected. */
	DECIDED,

	/** The request may run: the quorum was reached, the policy approves automatically, or an admin bypassed. */
	APPROVED,

	/** The request must not run: approval became impossible, or an admin rejected it alone. */
	REJECTED,

	EXPIRED,

	CANCELLED
}

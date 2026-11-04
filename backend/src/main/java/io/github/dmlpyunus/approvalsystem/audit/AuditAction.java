package io.github.dmlpyunus.approvalsystem.audit;

/** What an audit entry records: one per event of the approval engine, and one per change an admin made. */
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

	CANCELLED,

	/** An admin added a user. */
	USER_ADDED,

	/** An admin changed a user's details. */
	USER_CHANGED,

	/** An admin closed a user's account. */
	USER_CLOSED,

	/** An admin opened a closed account again. */
	USER_REOPENED,

	/** An admin gave a user a new one-time password. */
	PASSWORD_RESET,

	/** An admin removed a user's linked phone: the user links one again. */
	CODE_RESET,

	/** An admin changed the rule of a level. */
	RULE_CHANGED,

	/** An admin connected a system. */
	SYSTEM_ADDED,

	/** An admin changed a connected system's details. */
	SYSTEM_CHANGED,

	/** An admin gave a connected system a new key. */
	SYSTEM_KEY_RENEWED,

	/** An admin closed a connected system. */
	SYSTEM_CLOSED,

	/** An admin opened a closed system again. */
	SYSTEM_REOPENED
}

package io.github.dmlpyunus.approvalsystem.audit;

/**
 * What an audit entry records: one per event of the approval engine, one per change an admin made, and one per account
 * event.
 */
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

	/** The first admin was created from the environment; nobody acted. */
	ADMIN_CREATED,

	/** An admin was recovered from the server; nobody acted. */
	ADMIN_RECOVERED,

	/** A person chose a password of their own, at the first login or later. */
	PASSWORD_CHANGED,

	/** A person linked a phone. */
	CODE_LINKED,

	/** Code entry closed after too many wrong codes in a row. */
	CODE_LOCKED,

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

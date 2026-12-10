package io.github.dmlpyunus.approvalsystem.notification;

/**
 * What a message tells its recipient. The text is written from the kind and the facts kept with the message: those of
 * a request, and for {@link #ADMIN_ACTION}, which is about no request, those of an admin's change.
 */
enum MessageKind {

	/** A request waits for an approver's decision. */
	NEW_REQUEST,

	/** Half of the time to decide has passed, and the approver has not. */
	FIRST_REMINDER,

	/** 90% of the time to decide has passed, and the approver has not. */
	SECOND_REMINDER,

	/** An admin approved a request alone, which tells every other admin. */
	BYPASS,

	/** A request asked for more approvals than there are approvers, and is decided by a majority of them. */
	QUORUM_REDUCED,

	/** A request has no eligible approver, so that only an admin can decide it. */
	NO_APPROVER,

	/**
	 * An admin made a change that every other admin is told of: one that asks for their one-time code, an approver or
	 * an admin added or opened again, a password or a code reset, a level's rule changed, a system connected, given a
	 * new key or opened again; or a new e-mail address or phone number of an approver or an admin, which the person is
	 * told of too, at the one they had, or the closing of one.
	 */
	ADMIN_ACTION
}

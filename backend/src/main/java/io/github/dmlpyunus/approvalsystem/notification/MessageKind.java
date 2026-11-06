package io.github.dmlpyunus.approvalsystem.notification;

/** What a message tells its recipient. The text is written from the kind and the facts kept with the message. */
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
	NO_APPROVER
}

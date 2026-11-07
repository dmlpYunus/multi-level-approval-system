package io.github.dmlpyunus.approvalsystem.notification;

/** Where a message is on its way to its recipient. */
enum Delivery {

	/** A sender exists for the channel and has not delivered the message yet. */
	WAITING,

	/** The sender delivered it. It is never sent again. */
	SENT,

	/** The sender did not deliver it before it was of no use. */
	FAILED,

	/**
	 * It was not sent, as it was of no use any more: its recipient's account was closed, or it asked for a decision that
	 * the request no longer waits for, or no longer waits for from them.
	 */
	DROPPED,

	/** Nothing sends the channel: the message is there for the test boxes, which the demo data turns on. */
	NO_SENDER
}

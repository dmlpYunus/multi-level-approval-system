package io.github.dmlpyunus.approvalsystem.notification;

/** Where a message is on its way to its recipient. */
enum Delivery {

	/** A sender exists for the channel and has not delivered the message yet. */
	WAITING,

	/** The sender delivered it. It is never sent again. */
	SENT,

	/** The sender did not deliver it before it was of no use. */
	FAILED,

	/** It was not sent, as the request it is about is no longer waiting for a decision. */
	DROPPED,

	/** Nothing sends the channel: the message is there for the test boxes, which the demo data turns on. */
	NO_SENDER
}

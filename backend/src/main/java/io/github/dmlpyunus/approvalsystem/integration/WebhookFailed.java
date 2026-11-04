package io.github.dmlpyunus.approvalsystem.integration;

/**
 * A webhook was not delivered: the receiver answered with something but 2xx, did not answer in time, or could not be
 * reached. The message names the webhook's message id and what went wrong, never the address, the body or a
 * signature: it may end up in a log line.
 */
class WebhookFailed extends RuntimeException {

	WebhookFailed(String message) {
		super(message);
	}

	WebhookFailed(String message, Throwable cause) {
		super(message, cause);
	}
}

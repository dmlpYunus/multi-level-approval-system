package io.github.dmlpyunus.approvalsystem.integration;

/**
 * A webhook was not delivered: the receiver answered with something but 2xx, did not answer in time, or could not be
 * reached. The message names the webhook's message id and what went wrong, never the address, the body or a
 * signature: it may end up in a log line, and it is all that the handler of uncaught exceptions of asynchronous
 * methods logs of it, as one warning without a trace. The cause, when there is one, is the JDK's exception as it was
 * and keeps its text, which may name the address: it is there for whoever catches this exception, and is not logged.
 */
public class WebhookFailed extends RuntimeException {

	public WebhookFailed(String message) {
		super(message);
	}

	public WebhookFailed(String message, Throwable cause) {
		super(message, cause);
	}
}

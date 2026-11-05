package io.github.dmlpyunus.approvalsystem.integration;

/**
 * Makes the failed webhooks that the tests of other packages need: the constructors of {@link WebhookFailed} are not
 * public, since nothing outside this package throws one. Public, for the tests of other packages.
 */
public final class FailedWebhooks {

	private FailedWebhooks() {
	}

	/** A webhook that was not delivered, as the sender throws it, with the cause that the JDK gave. */
	public static WebhookFailed failure(String message, Throwable cause) {
		return new WebhookFailed(message, cause);
	}
}

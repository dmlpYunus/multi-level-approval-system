package io.github.dmlpyunus.approvalsystem.integration;

/** Thrown when a change that an admin asks for is refused by the rules of connected systems, whoever asks. */
public class SystemRefused extends RuntimeException {

	public enum Reason {
		/** Another system has the code already, a closed one too: a code is never given to a second system. */
		CODE_TAKEN,
		/** The system is one of the demo itself, and the demo data is on: the demo's systems stay as shipped. */
		DEMO_DATA,
		/**
		 * The webhook address is a private one, which the gate does not call unless {@code app.webhooks.allow-private}
		 * allows it: a 400, as the address is the admin's to give again.
		 */
		WEBHOOK_PRIVATE
	}

	private final Reason reason;

	SystemRefused(Reason reason, String message) {
		super(message);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}

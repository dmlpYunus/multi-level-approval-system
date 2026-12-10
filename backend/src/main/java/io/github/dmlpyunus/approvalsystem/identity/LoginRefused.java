package io.github.dmlpyunus.approvalsystem.identity;

/**
 * Thrown when a login is refused for a reason that the person may be told: only after the password was right, so that
 * it tells nobody anything about an account they could not log in to anyway. A wrong password, an unknown username and
 * a closed account are no such refusal, they are all the same answer.
 */
public class LoginRefused extends RuntimeException {

	public enum Reason {
		/** The password is right, but it was a one-time password and its time is over: an admin gives a new one. */
		ONE_TIME_PASSWORD_EXPIRED
	}

	private final Reason reason;

	LoginRefused(Reason reason, String message) {
		super(message);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}

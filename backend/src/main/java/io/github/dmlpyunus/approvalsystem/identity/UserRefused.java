package io.github.dmlpyunus.approvalsystem.identity;

/** Thrown when a change that an admin asks for is refused by the rules of users, whoever asks. */
public class UserRefused extends RuntimeException {

	public enum Reason {
		/** Another user has the username already. */
		USERNAME_TAKEN,
		/** An admin asked to close their own account. */
		OWN_ACCOUNT,
		/** The user is the last active admin, and the system never has none. */
		LAST_ADMIN,
		/** The user's role gives no codes, so there is no phone of theirs to reset. */
		NO_PHONE_FOR_ROLE
	}

	private final Reason reason;

	UserRefused(Reason reason, String message) {
		super(message);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}

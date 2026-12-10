package io.github.dmlpyunus.approvalsystem.identity;

import java.time.Instant;
import java.util.Optional;

/**
 * Thrown when a step of a person's first login, or a change of their own password, is refused, and when an admin's
 * reset of a person's password or code is, or an admin's change, closing or reopening of one of the demo's own
 * accounts.
 */
public class SetupRefused extends RuntimeException {

	public enum Reason {
		/** The token belongs to nobody who can log in: the user is gone, or closed, or their credentials changed. */
		NO_ACCOUNT,
		/**
		 * Not while the demo data is on, where the demo people share their passwords and codes: the step, the reset, or
		 * a change, a closing or a reopening of one of the demo's own accounts.
		 */
		DEMO_DATA,
		/** The current password given is not the person's. */
		WRONG_PASSWORD,
		/** The person has a linked code already, so there is no phone to set up. */
		CODE_LINKED,
		/** The person's role gives no codes, so there is no phone for them to link. */
		CODE_NOT_FOR_ROLE,
		/** A setup for the person was started at the same moment and got there first, and its key stands. */
		CODE_SETUP_RACE,
		/** The code is wrong, or no setup waits for one. */
		CODE_REFUSED,
		/** The code is right but was used before, it or a later one: the next code is needed. */
		CODE_USED,
		/** Too many wrong codes in a row: code entry is closed for the person for a while. */
		CODE_LOCKED
	}

	private final Reason reason;

	/** When code entry opens again, for {@link Reason#CODE_LOCKED}; null for any other, and where it is not known. */
	private final Instant lockedUntil;

	SetupRefused(Reason reason, String message) {
		this(reason, message, null);
	}

	SetupRefused(Reason reason, String message, Instant lockedUntil) {
		super(message);
		this.reason = reason;
		this.lockedUntil = lockedUntil;
	}

	public Reason reason() {
		return reason;
	}

	/** When code entry opens again, for {@link Reason#CODE_LOCKED} where it is known; empty for any other. */
	public Optional<Instant> lockedUntil() {
		return Optional.ofNullable(lockedUntil);
	}
}

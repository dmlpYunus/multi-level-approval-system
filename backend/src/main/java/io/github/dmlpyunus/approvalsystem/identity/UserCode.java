package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.approval.UserId;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The one-time code of a person: the secret their phone and the server share, and what the server remembers of the
 * codes it was given, to refuse a code it has already accepted and to close code entry after too many wrong ones.
 * <p>
 * The secret is kept only as sealed by the SecretCipher, in the Base32 a phone app takes. A code without
 * {@code linkedAt} is a setup that waits for its first code: it is not linked, so no decision's code is checked
 * against it, and only the code that confirms the setup is. A setup that is started again is given a new secret and
 * forgets what was tried on the old one.
 * This class has no {@code toString}, so that a log line cannot print the sealed secret.
 */
@Entity
@Table(name = "user_code")
class UserCode {

	/** Wrong codes in a row that close code entry. */
	private static final int MAX_FAILURES = 5;

	/** How long code entry stays closed. */
	private static final Duration LOCKOUT = Duration.ofMinutes(5);

	@Id
	private UUID userId;

	private String secret;

	private Instant linkedAt;

	private Long lastStep;

	private int failures;

	private Instant lockedUntil;

	protected UserCode() {
		// for JPA
	}

	private UserCode(UUID userId, String sealedSecret, Instant linkedAt) {
		this.userId = Objects.requireNonNull(userId, "userId");
		this.secret = Objects.requireNonNull(sealedSecret, "sealedSecret");
		this.linkedAt = linkedAt;
	}

	/** A code that is linked at once, as {@code OneTimeCodes.linkNow} makes it. {@code now} is when it was linked. */
	static UserCode linked(UserId user, String sealedSecret, Instant now) {
		return new UserCode(user.value(), sealedSecret, Objects.requireNonNull(now, "now"));
	}

	/** A setup that waits for its first code, as {@code OneTimeCodes.startSetup} makes it. */
	static UserCode waiting(UserId user, String sealedSecret) {
		return new UserCode(user.value(), sealedSecret, null);
	}

	/** Whether the person's phone is linked. A setup that waits for its first code is not. */
	boolean linked() {
		return linkedAt != null;
	}

	/** Whether code entry is closed at {@code now}. It opens again at the moment {@code lockedUntil} names. */
	boolean lockedAt(Instant now) {
		return lockedUntil != null && lockedUntil.isAfter(now);
	}

	/** Whether a code of {@code step} may still be accepted: it must be later than the last one that was. */
	boolean allows(long step) {
		return lastStep == null || step > lastStep;
	}

	/** The first step from {@code step} on whose code may be accepted: {@code step}, or the one after the last used. */
	long firstAllowedFrom(long step) {
		return lastStep == null ? step : Math.max(step, lastStep + 1);
	}

	/** The secret as sealed by the SecretCipher. */
	String sealedSecret() {
		return secret;
	}

	/**
	 * Gives a setup that was not confirmed a new secret. What was tried on the old one says nothing of the new, so the
	 * wrong codes, the last step used and a closed code entry are forgotten with it.
	 *
	 * @throws IllegalStateException when the code is linked: a phone that is linked is not replaced this way
	 */
	void restart(String sealedSecret) {
		if (linked()) {
			throw new IllegalStateException("A linked code is not set up again");
		}
		this.secret = Objects.requireNonNull(sealedSecret, "sealedSecret");
		this.lastStep = null;
		this.failures = 0;
		this.lockedUntil = null;
	}

	/** Links the code: the person's phone showed a right code for it, which {@link #accepted} noted. */
	void link(Instant now) {
		this.linkedAt = Objects.requireNonNull(now, "now");
	}

	/** Notes that the code of {@code step} was accepted. Wrong codes before it no longer count. */
	void accepted(long step) {
		this.lastStep = step;
		this.failures = 0;
	}

	/**
	 * Counts a wrong code. The fifth in a row closes code entry for five minutes from {@code now} and starts the
	 * count again.
	 *
	 * @return whether this wrong code closed code entry
	 */
	boolean refused(Instant now) {
		failures++;
		if (failures < MAX_FAILURES) {
			return false;
		}
		failures = 0;
		lockedUntil = now.plus(LOCKOUT);
		return true;
	}
}

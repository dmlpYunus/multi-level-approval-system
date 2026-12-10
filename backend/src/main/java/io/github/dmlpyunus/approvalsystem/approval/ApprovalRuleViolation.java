package io.github.dmlpyunus.approvalsystem.approval;

import java.time.Instant;
import java.util.Optional;

/**
 * Thrown when an action on an approval request breaks one of the business rules, and when the one-time code that a
 * decision or an admin's change asks for is not accepted, see {@link CodeVerifier#requireAccepted}.
 */
public class ApprovalRuleViolation extends RuntimeException {

	public enum Violation {
		/** The request has already been decided, expired or cancelled. */
		NOT_PENDING,
		/** The deadline has passed. */
		DEADLINE_PASSED,
		/** The user is not one of the request's eligible approvers. */
		NOT_ELIGIBLE,
		/** The approver has already decided on this request. */
		ALREADY_DECIDED,
		/** Nobody may approve or bypass their own request. */
		OWN_REQUEST,
		/** The action needs a reason. */
		REASON_REQUIRED,
		/** Only the requester may do this. */
		NOT_REQUESTER,
		/** The one-time code the decision or the admin's change needs is missing or wrong. */
		CODE_REFUSED,
		/** The one-time code is right but was used before, it or a later one: the next code is needed. */
		CODE_USED,
		/** Too many wrong one-time codes in a row: code entry is closed for the person for a while. */
		CODE_LOCKED
	}

	private final Violation violation;

	/** When code entry opens again, for {@link Violation#CODE_LOCKED}; null for any other, and where it is not known. */
	private final Instant lockedUntil;

	ApprovalRuleViolation(Violation violation, String message) {
		this(violation, message, null);
	}

	ApprovalRuleViolation(Violation violation, String message, Instant lockedUntil) {
		super(message);
		this.violation = violation;
		this.lockedUntil = lockedUntil;
	}

	public Violation violation() {
		return violation;
	}

	/** When code entry opens again, for {@link Violation#CODE_LOCKED} where it is known; empty for any other. */
	public Optional<Instant> lockedUntil() {
		return Optional.ofNullable(lockedUntil);
	}
}

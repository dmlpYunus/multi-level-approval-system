package io.github.dmlpyunus.approvalsystem.approval;

/** Thrown when an action on an approval request breaks one of the business rules. */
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
		/** The one-time code the decision needs is missing, wrong, or one that was used before. */
		CODE_REFUSED,
		/** Too many wrong one-time codes in a row: code entry is closed for the person for a while. */
		CODE_LOCKED
	}

	private final Violation violation;

	ApprovalRuleViolation(Violation violation, String message) {
		super(message);
		this.violation = violation;
	}

	public Violation violation() {
		return violation;
	}
}

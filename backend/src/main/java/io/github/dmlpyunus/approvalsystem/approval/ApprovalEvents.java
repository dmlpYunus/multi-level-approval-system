package io.github.dmlpyunus.approvalsystem.approval;

import org.springframework.modulith.events.Externalized;

import java.time.Instant;
import java.util.Set;

/**
 * Events published by the approval engine. Other modules react to these, and every event is also
 * published to the Kafka topic {@value #TOPIC}, keyed by the subject's id so that the events about
 * one subject stay in order.
 */
public final class ApprovalEvents {

	public static final String TOPIC = "approval-events";

	private static final String BY_SUBJECT = TOPIC + "::#{subject().id()}";

	private ApprovalEvents() {
	}

	/** A request is waiting for decisions. Notify {@code eligibleApprovers}, and admins when the quorum is reduced or admin-only. */
	@Externalized(BY_SUBJECT)
	public record ApprovalRequested(RequestId requestId, SubjectRef subject, int level, Set<UserId> eligibleApprovers,
			Quorum quorum, ApprovalPolicy policy, Instant deadline) {
	}

	/**
	 * An eligible approver decided. When the decision settles the request, the outcome event follows it.
	 * The reason stays with the request: it is shown to approvers and admins only.
	 */
	@Externalized(BY_SUBJECT)
	public record DecisionRecorded(RequestId requestId, SubjectRef subject, UserId approver, Decision.Verdict verdict) {
	}

	/** The request may run. {@code bypassedBy} is the admin who approved it alone, or {@code null}. */
	@Externalized(BY_SUBJECT)
	public record ApprovalGranted(RequestId requestId, SubjectRef subject, UserId bypassedBy, String reason) {
	}

	/** The request must not run. {@code rejectedByAdmin} is set when an admin rejected it alone. */
	@Externalized(BY_SUBJECT)
	public record ApprovalRejected(RequestId requestId, SubjectRef subject, UserId rejectedByAdmin, String reason) {
	}

	@Externalized(BY_SUBJECT)
	public record ApprovalExpired(RequestId requestId, SubjectRef subject) {
	}

	@Externalized(BY_SUBJECT)
	public record ApprovalCancelled(RequestId requestId, SubjectRef subject) {
	}
}

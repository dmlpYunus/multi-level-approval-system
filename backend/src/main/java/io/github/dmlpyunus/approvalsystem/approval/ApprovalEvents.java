package io.github.dmlpyunus.approvalsystem.approval;

import java.time.Instant;
import java.util.Set;

/** Events published by the approval engine. Other modules react to these. */
public final class ApprovalEvents {

	private ApprovalEvents() {
	}

	/** A request is waiting for decisions. Notify {@code eligibleApprovers}, and admins when the quorum is reduced or admin-only. */
	public record ApprovalRequested(RequestId requestId, SubjectRef subject, int level, Set<UserId> eligibleApprovers,
			Quorum quorum, ApprovalPolicy policy, Instant deadline) {
	}

	/** The request may run. {@code bypassedBy} is the admin who approved it alone, or {@code null}. */
	public record ApprovalGranted(RequestId requestId, SubjectRef subject, UserId bypassedBy, String reason) {
	}

	/** The request must not run. {@code rejectedByAdmin} is set when an admin rejected it alone. */
	public record ApprovalRejected(RequestId requestId, SubjectRef subject, UserId rejectedByAdmin, String reason) {
	}

	public record ApprovalExpired(RequestId requestId, SubjectRef subject) {
	}

	public record ApprovalCancelled(RequestId requestId, SubjectRef subject) {
	}
}

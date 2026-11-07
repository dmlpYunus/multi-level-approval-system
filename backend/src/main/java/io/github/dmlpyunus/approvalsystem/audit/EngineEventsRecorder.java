package io.github.dmlpyunus.approvalsystem.audit;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalCancelled;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalExpired;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalGranted;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRejected;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRequested;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.DecisionRecorded;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Records the approval engine's events, all but its reminders ({@code ApprovalReminderDue}), as they are published,
 * inside the engine's transaction: a change and its audit entry are committed together or not at all, and the trail
 * keeps the order in which things happened.
 * The engine's events reach Kafka only after the commit, and not necessarily in order, so the trail does not
 * read them from there.
 */
@Component
class EngineEventsRecorder {

	private final AuditTrail trail;

	EngineEventsRecorder(AuditTrail trail) {
		this.trail = trail;
	}

	@EventListener
	void on(ApprovalRequested event) {
		boolean automatic = event.quorum().automatic();
		trail.append(AuditFact.submitted(event.requestId().value(), event.subject(), event.occurredAt(),
				event.requester().value(), event.level(), event.quorum().required(), event.quorum().eligible(),
				automatic ? null : event.deadline(), event.title(), event.details()));
	}

	@EventListener
	void on(DecisionRecorded event) {
		trail.append(AuditFact.decided(event.requestId().value(), event.subject(), event.occurredAt(),
				event.approver().value(), event.verdict(), event.reason()));
	}

	@EventListener
	void on(ApprovalGranted event) {
		trail.append(AuditFact.approved(event.requestId().value(), event.subject(), event.occurredAt(),
				id(event.bypassedBy()), event.reason()));
	}

	@EventListener
	void on(ApprovalRejected event) {
		trail.append(AuditFact.rejected(event.requestId().value(), event.subject(), event.occurredAt(),
				id(event.rejectedByAdmin()), event.reason()));
	}

	@EventListener
	void on(ApprovalExpired event) {
		trail.append(AuditFact.expired(event.requestId().value(), event.subject(), event.occurredAt()));
	}

	@EventListener
	void on(ApprovalCancelled event) {
		trail.append(AuditFact.cancelled(event.requestId().value(), event.subject(), event.occurredAt(),
				event.cancelledBy().value()));
	}

	private static UUID id(UserId user) {
		return user == null ? null : user.value();
	}
}

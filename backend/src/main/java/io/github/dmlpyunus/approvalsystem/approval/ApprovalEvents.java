package io.github.dmlpyunus.approvalsystem.approval;

import org.springframework.modulith.events.Externalized;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Events published by the approval engine. Other modules react to these, and every event is also
 * published to the Kafka topic {@value #TOPIC}, keyed by the subject's id. Each event is published on
 * its own after its commit, so the topic promises no order between events, not even between those about
 * one subject.
 */
public final class ApprovalEvents {

	public static final String TOPIC = "approval-events";

	private static final String BY_SUBJECT = TOPIC + "::#{subject().id()}";

	private ApprovalEvents() {
	}

	/**
	 * Someone asked for approval. Every request starts with this event, an automatic one too, which is
	 * granted right after it. While it waits, notify {@code eligibleApprovers}, and admins when the quorum is
	 * reduced or admin-only. {@code title} and {@code details} are what the sender wrote.
	 */
	@Externalized(BY_SUBJECT)
	public record ApprovalRequested(RequestId requestId, SubjectRef subject, int level, UserId requester,
			Set<UserId> eligibleApprovers, Quorum quorum, ApprovalPolicy policy, Instant deadline, Instant occurredAt,
			String title, List<Detail> details) {
	}

	/** An eligible approver decided. When the decision settles the request, the outcome event follows it. */
	@Externalized(BY_SUBJECT)
	public record DecisionRecorded(RequestId requestId, SubjectRef subject, UserId approver, Decision.Verdict verdict,
			String reason, Instant occurredAt) {
	}

	/** The request may run. {@code bypassedBy} is the admin who approved it alone, or {@code null}. */
	@Externalized(BY_SUBJECT)
	public record ApprovalGranted(RequestId requestId, SubjectRef subject, UserId bypassedBy, String reason,
			Instant occurredAt) {
	}

	/** The request must not run. {@code rejectedByAdmin} is set when an admin rejected it alone. */
	@Externalized(BY_SUBJECT)
	public record ApprovalRejected(RequestId requestId, SubjectRef subject, UserId rejectedByAdmin, String reason,
			Instant occurredAt) {
	}

	/**
	 * Time is running out for a request that is still pending: at half of its time ({@link Reminder#FIRST}) and at 90%
	 * ({@link Reminder#SECOND}). Each is published once. Remind {@code awaiting}, the eligible approvers who have not
	 * decided yet, and by SMS when {@code smsEnabled} says the level asks for it, or at the second reminder whatever the
	 * level. {@code deadline} is when the request expires. No event is published when nobody is awaiting.
	 */
	@Externalized(BY_SUBJECT)
	public record ApprovalReminderDue(RequestId requestId, SubjectRef subject, Reminder reminder, Set<UserId> awaiting,
			boolean smsEnabled, Instant deadline, Instant occurredAt) {

		public enum Reminder {
			FIRST, SECOND
		}
	}

	@Externalized(BY_SUBJECT)
	public record ApprovalExpired(RequestId requestId, SubjectRef subject, Instant occurredAt) {
	}

	@Externalized(BY_SUBJECT)
	public record ApprovalCancelled(RequestId requestId, SubjectRef subject, UserId cancelledBy, Instant occurredAt) {
	}
}

package io.github.dmlpyunus.approvalsystem.audit;

import io.github.dmlpyunus.approvalsystem.approval.Decision.Verdict;
import io.github.dmlpyunus.approvalsystem.approval.Detail;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What one event of the approval engine, one change an admin made, or one account event says happened, before it takes
 * its place in the chain. {@code eventKey} names the fact itself: a request has one submission, one decision per
 * approver and one outcome, and the database holds each of them once. {@code details} belong to a submission alone, and
 * a
 * {@code title} to a submission and to an admin change. An admin change concerns no request: it has no
 * {@code requestId}, its subject is what was changed, its title is the name of that, and {@code changes} are the
 * values before and after. An account event, such as a password chosen or a code entry locked, concerns no request
 * either: its subject is the user, and its actor is the person, or none when the server acted.
 */
record AuditFact(String eventKey, Instant occurredAt, AuditAction action, UUID requestId, SubjectRef subject,
		UUID actorId, Integer level, Integer requiredApprovals, Integer eligibleApprovers, Instant deadline,
		Verdict verdict, String reason, boolean bypass, String title, List<Detail> details, List<Change> changes) {

	/** {@code title} and {@code details} are what the sender wrote. Without a title, neither is recorded. */
	static AuditFact submitted(UUID request, SubjectRef subject, Instant at, UUID requester, Integer level,
			Integer requiredApprovals, Integer eligibleApprovers, Instant deadline, String title,
			List<Detail> details) {
		return new AuditFact(key(request, "submitted"), at, AuditAction.SUBMITTED, request, subject, requester, level,
				requiredApprovals, eligibleApprovers, deadline, null, null, false, title, details, null);
	}

	static AuditFact decided(UUID request, SubjectRef subject, Instant at, UUID approver, Verdict verdict, String reason) {
		return new AuditFact(key(request, "decision/" + approver), at, AuditAction.DECIDED, request, subject, approver,
				null, null, null, null, verdict, reason, false, null, null, null);
	}

	/** {@code bypassedBy} is the admin who approved alone, or null when the quorum or the policy did. */
	static AuditFact approved(UUID request, SubjectRef subject, Instant at, UUID bypassedBy, String reason) {
		return outcome(AuditAction.APPROVED, request, subject, at, bypassedBy, reason, bypassedBy != null);
	}

	/** {@code admin} is the admin who rejected alone, or null when approval became impossible. */
	static AuditFact rejected(UUID request, SubjectRef subject, Instant at, UUID admin, String reason) {
		return outcome(AuditAction.REJECTED, request, subject, at, admin, reason, false);
	}

	static AuditFact expired(UUID request, SubjectRef subject, Instant at) {
		return outcome(AuditAction.EXPIRED, request, subject, at, null, null, false);
	}

	static AuditFact cancelled(UUID request, SubjectRef subject, Instant at, UUID requester) {
		return outcome(AuditAction.CANCELLED, request, subject, at, requester, null, false);
	}

	/** A request ends once, so its outcome has one key, whatever the outcome was. */
	private static AuditFact outcome(AuditAction action, UUID request, SubjectRef subject, Instant at, UUID actor,
			String reason, boolean bypass) {
		return new AuditFact(key(request, "outcome"), at, action, request, subject, actor, null, null, null, null, null,
				reason, bypass, null, null, null);
	}

	/** An admin's change. Nothing but the change itself says which one it is, so each gets a key of its own. */
	static AuditFact adminChange(AdminChange change) {
		return adminChange(UUID.randomUUID(), change);
	}

	/** An admin's change under the key {@code admin/<id>}. */
	static AuditFact adminChange(UUID id, AdminChange change) {
		AdminChange.Target target = change.target();
		return new AuditFact("admin/" + id, change.occurredAt(), change.action(), null,
				SubjectRef.of(target.type(), target.id()), change.actorId(), null, null, null, null, null, null, false,
				target.name(), null, change.changes());
	}

	/** An account event, which records no value. Like an admin's change it gets a key of its own. */
	static AuditFact accountEvent(AccountEvent event) {
		AdminChange.Target target = event.target();
		return new AuditFact("account/" + UUID.randomUUID(), event.occurredAt(), event.action(), null,
				SubjectRef.of(target.type(), target.id()), event.actorId(), null, null, null, null, null, null, false,
				target.name(), null, List.of());
	}

	private static String key(UUID request, String what) {
		return "request/" + request + "/" + what;
	}
}

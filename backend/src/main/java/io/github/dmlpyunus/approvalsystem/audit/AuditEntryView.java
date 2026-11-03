package io.github.dmlpyunus.approvalsystem.audit;

import io.github.dmlpyunus.approvalsystem.approval.Decision.Verdict;
import io.github.dmlpyunus.approvalsystem.approval.Detail;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An audit entry as an admin reads it. {@code actorId} is null when the engine acted on its own: the quorum was
 * reached or became impossible, the policy approved automatically, or the deadline passed. {@code level},
 * {@code requiredApprovals}, {@code eligibleApprovers} and {@code deadline} are set on {@code SUBMITTED} entries,
 * {@code verdict} on {@code DECIDED} ones; {@code bypass} marks an admin who approved alone. {@code title} is what the
 * sender called the request, on every entry about it, and {@code details} are the lines the sender gave it, on its
 * {@code SUBMITTED} entry only; both are null where the submission was recorded before titles existed.
 */
public record AuditEntryView(long seq, Instant occurredAt, Instant recordedAt, AuditAction action, UUID requestId,
		SubjectRef subject, UUID actorId, Integer level, Integer requiredApprovals, Integer eligibleApprovers,
		Instant deadline, Verdict verdict, String reason, boolean bypass, String previousHash, String hash,
		String title, List<Detail> details) {
}

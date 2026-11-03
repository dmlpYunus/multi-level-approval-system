package io.github.dmlpyunus.approvalsystem.approval;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An approval request as an approver or admin sees it. Counts are always there; {@code votes} only for admins
 * and for an approver who has decided, {@code eligibleApproverIds} only for admins. See docs/business-rules.md.
 * {@code title} and {@code details} are what the sender wrote.
 */
public record ApprovalView(UUID id, SubjectRef subject, String title, List<Detail> details, int level,
		ApprovalStatus status, UUID requesterId, Instant submittedAt, Instant deadline, int eligibleApprovers,
		int requiredApprovals, long approvals, long rejections, boolean quorumReduced, boolean adminOnly,
		boolean otpRequired, boolean decidedByMe, List<UUID> eligibleApproverIds, List<VoteView> votes) {
}

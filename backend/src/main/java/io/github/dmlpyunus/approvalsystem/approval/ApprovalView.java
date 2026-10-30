package io.github.dmlpyunus.approvalsystem.approval;

import java.time.Instant;
import java.util.UUID;

/** An approval request as an approver or admin sees it. */
public record ApprovalView(UUID id, SubjectRef subject, int level, ApprovalStatus status, Instant deadline,
		int eligibleApprovers, int requiredApprovals, long approvals, long rejections, boolean quorumReduced,
		boolean adminOnly, boolean otpRequired) {
}

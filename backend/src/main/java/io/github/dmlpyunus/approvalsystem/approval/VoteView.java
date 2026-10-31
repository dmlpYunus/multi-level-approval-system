package io.github.dmlpyunus.approvalsystem.approval;

import io.github.dmlpyunus.approvalsystem.approval.Decision.Verdict;

import java.time.Instant;
import java.util.UUID;

/** One approver's decision as others may see it, once they are allowed to. */
public record VoteView(UUID approverId, Verdict verdict, Instant decidedAt, String reason) {
}

package io.github.dmlpyunus.approvalsystem.integration;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * A request as the system that sent it sees it: its own id, the gate's id for it, where it stands and, while it
 * waits, by when it must be decided. Nothing of how it is decided, such as the level, the approvals or who gave them.
 *
 * @param id the system's own id for the request
 * @param requestId the gate's id for it
 * @param decideBy when the request expires if nobody decides; set while it is pending approval
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SystemRequestView(String id, UUID requestId, ApprovalStatus status, Instant decideBy) {
}

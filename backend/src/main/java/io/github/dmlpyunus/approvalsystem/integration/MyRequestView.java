package io.github.dmlpyunus.approvalsystem.integration;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalStatus;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalView;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A request as the person it was sent for sees it: what it is, where it stands and, while it waits, by when it must be
 * decided. Nothing of how it is decided, such as the level, the approvals, who gave them or why.
 *
 * @param requestId the gate's id for it
 * @param type the code its system files requests under, such as {@code price-change}; what it is called is for
 * the screen to say, from {@link RequestTypeView}, in the language it is read in
 * @param decideBy when the request expires if nobody decides; set while it is pending approval
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MyRequestView(UUID requestId, String type, String title, ApprovalStatus status,
		Instant submittedAt, Instant decideBy) {

	/** The request as its requester sees it. */
	static MyRequestView of(ApprovalView request) {
		boolean pending = request.status() == ApprovalStatus.PENDING_APPROVAL;
		return new MyRequestView(request.id(), request.subject().type(), request.title(), request.status(),
				request.submittedAt(), pending ? request.deadline() : null);
	}

	/**
	 * The requests as their requester sees them, in the order given. The engine reads the pending requests and then the
	 * settled ones, so a request that settles in between is read twice: it is listed once, where it was first read.
	 */
	static List<MyRequestView> listOf(List<ApprovalView> requests) {
		Map<UUID, MyRequestView> listed = new LinkedHashMap<>();
		for (ApprovalView request : requests) {
			listed.putIfAbsent(request.id(), of(request));
		}
		return List.copyOf(listed.values());
	}
}

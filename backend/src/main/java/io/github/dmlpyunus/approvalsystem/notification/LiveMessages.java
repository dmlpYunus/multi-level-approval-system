package io.github.dmlpyunus.approvalsystem.notification;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalCancelled;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalExpired;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalGranted;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRejected;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRequested;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.DecisionRecorded;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents.OrderPlaced;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents.OrderSettled;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/**
 * Turns the modules' events into live messages for the people they concern: a request's eligible approvers
 * and every admin hear about the request, a trader hears about their own orders.
 */
@Component
class LiveMessages {

	/** The {@code request} message. */
	record RequestChanged(UUID requestId, Change change) {
	}

	/** The {@code order} message. */
	record OrderChanged(UUID orderId) {
	}

	enum Change {
		SUBMITTED, DECIDED, CLOSED
	}

	private final LiveUpdates live;
	private final ApprovalService approvals;

	LiveMessages(LiveUpdates live, ApprovalService approvals) {
		this.live = live;
		this.approvals = approvals;
	}

	@ApplicationModuleListener
	void on(ApprovalRequested event) {
		request(event.requestId(), event.eligibleApprovers(), Change.SUBMITTED);
	}

	@ApplicationModuleListener
	void on(DecisionRecorded event) {
		request(event.requestId(), Change.DECIDED);
	}

	@ApplicationModuleListener
	void on(ApprovalGranted event) {
		request(event.requestId(), Change.CLOSED);
	}

	@ApplicationModuleListener
	void on(ApprovalRejected event) {
		request(event.requestId(), Change.CLOSED);
	}

	@ApplicationModuleListener
	void on(ApprovalExpired event) {
		request(event.requestId(), Change.CLOSED);
	}

	@ApplicationModuleListener
	void on(ApprovalCancelled event) {
		request(event.requestId(), Change.CLOSED);
	}

	@ApplicationModuleListener
	void on(OrderPlaced event) {
		live.toUser(event.trader(), "order", new OrderChanged(event.orderId()));
	}

	@ApplicationModuleListener
	void on(OrderSettled event) {
		live.toUser(event.trader(), "order", new OrderChanged(event.orderId()));
	}

	private void request(RequestId id, Change change) {
		request(id, approvals.eligibleApprovers(id), change);
	}

	private void request(RequestId id, Set<UserId> eligible, Change change) {
		live.toApproversAndAdmins(eligible, "request", new RequestChanged(id.value(), change));
	}
}

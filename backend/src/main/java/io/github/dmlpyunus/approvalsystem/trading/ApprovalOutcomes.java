package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalCancelled;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalExpired;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalGranted;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRejected;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.function.Consumer;

/** Moves orders along as the approval engine decides on them. Requests about other subjects are ignored. */
@Component
class ApprovalOutcomes {

	private final TradeOrderRepository orders;

	ApprovalOutcomes(TradeOrderRepository orders) {
		this.orders = orders;
	}

	@ApplicationModuleListener
	void on(ApprovalGranted event) {
		apply(event.subject(), TradeOrder::approved);
	}

	@ApplicationModuleListener
	void on(ApprovalRejected event) {
		apply(event.subject(), TradeOrder::rejected);
	}

	@ApplicationModuleListener
	void on(ApprovalExpired event) {
		apply(event.subject(), TradeOrder::expired);
	}

	@ApplicationModuleListener
	void on(ApprovalCancelled event) {
		apply(event.subject(), TradeOrder::cancelled);
	}

	private void apply(SubjectRef subject, Consumer<TradeOrder> outcome) {
		if (!TradingService.SUBJECT_TYPE.equals(subject.type())) {
			return;
		}
		UUID orderId = UUID.fromString(subject.id());
		TradeOrder order = orders.findById(orderId).orElseThrow(() -> new UnknownOrder(orderId));
		outcome.accept(order);
	}
}

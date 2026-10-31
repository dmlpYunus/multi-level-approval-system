package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalCancelled;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalExpired;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalGranted;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRejected;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;
import java.util.function.Consumer;

/** Moves orders along as the approval engine decides on them. Requests about other subjects are ignored. */
@Component
class ApprovalOutcomes {

	private final TradeOrderRepository orders;

	private final Clock clock;

	ApprovalOutcomes(TradeOrderRepository orders, Clock clock) {
		this.orders = orders;
		this.clock = clock;
	}

	@ApplicationModuleListener
	void on(ApprovalGranted event) {
		apply(event.subject(), order -> order.approved(clock.instant()));
	}

	@ApplicationModuleListener
	void on(ApprovalRejected event) {
		apply(event.subject(), order -> order.rejected(clock.instant()));
	}

	@ApplicationModuleListener
	void on(ApprovalExpired event) {
		apply(event.subject(), order -> order.expired(clock.instant()));
	}

	@ApplicationModuleListener
	void on(ApprovalCancelled event) {
		apply(event.subject(), order -> order.cancelled(clock.instant()));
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

package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalCancelled;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalExpired;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalGranted;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRejected;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents.OrderSettled;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Moves orders along as the approval engine decides on them, and announces each order that settles.
 * Requests about other subjects are ignored.
 */
@Component
class ApprovalOutcomes {

	private final TradeOrderRepository orders;

	private final ApplicationEventPublisher publisher;

	private final Clock clock;

	ApprovalOutcomes(TradeOrderRepository orders, ApplicationEventPublisher publisher, Clock clock) {
		this.orders = orders;
		this.publisher = publisher;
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

	private void apply(SubjectRef subject, Predicate<TradeOrder> outcome) {
		if (!TradingService.SUBJECT_TYPE.equals(subject.type())) {
			return;
		}
		UUID orderId = UUID.fromString(subject.id());
		TradeOrder order = orders.findById(orderId).orElseThrow(() -> new UnknownOrder(orderId));
		if (outcome.test(order)) {
			publisher.publishEvent(new OrderSettled(order.id(), order.trader(), order.status()));
		}
	}
}

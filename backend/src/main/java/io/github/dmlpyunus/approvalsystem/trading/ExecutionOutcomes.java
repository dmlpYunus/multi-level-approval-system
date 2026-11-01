package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.execution.ExecutionEvents.OrderExecuted;
import io.github.dmlpyunus.approvalsystem.execution.ExecutionEvents.OrderNotExecuted;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents.OrderStatusChanged;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.function.Predicate;

/** Records what the exchange answered for each approved order, and announces the change. */
@Component
class ExecutionOutcomes {

	private final TradeOrderRepository orders;

	private final ApplicationEventPublisher publisher;

	ExecutionOutcomes(TradeOrderRepository orders, ApplicationEventPublisher publisher) {
		this.orders = orders;
		this.publisher = publisher;
	}

	@ApplicationModuleListener
	void on(OrderExecuted event) {
		apply(event.orderId(), TradeOrder::executed);
	}

	@ApplicationModuleListener
	void on(OrderNotExecuted event) {
		apply(event.orderId(), TradeOrder::notExecuted);
	}

	private void apply(UUID orderId, Predicate<TradeOrder> answer) {
		TradeOrder order = orders.findById(orderId).orElseThrow(() -> new UnknownOrder(orderId));
		if (answer.test(order)) {
			publisher.publishEvent(new OrderStatusChanged(order.id(), order.trader(), order.status()));
		}
	}
}

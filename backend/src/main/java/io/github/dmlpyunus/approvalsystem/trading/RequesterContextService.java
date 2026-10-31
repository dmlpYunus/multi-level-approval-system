package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.identity.UserLookup;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Puts an order next to its trader's own history for the approvers. */
@Service
@Transactional(readOnly = true)
class RequesterContextService {

	private final TradeOrderRepository orders;

	private final TradingService trading;

	private final UserLookup users;

	RequesterContextService(TradeOrderRepository orders, TradingService trading, UserLookup users) {
		this.orders = orders;
		this.trading = trading;
		this.users = users;
	}

	RequesterContext of(UUID orderId) {
		TradeOrder order = orders.findById(orderId).orElseThrow(() -> new UnknownOrder(orderId));
		UUID trader = order.trader().value();
		RequesterSignals signals = RequesterSignals.of(order, orders.findByTraderIdOrderByCreatedAtDesc(trader),
				trading::levelFor);
		return new RequesterContext(users.find(trader).orElse(null),
				signals.recent().stream().map(trading::view).toList(), signals.averageAmount(), signals.ratio(),
				signals.otherPending().stream().map(trading::view).toList(), signals.signals());
	}
}

package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.identity.UserLookup;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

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
		RequesterSignals signals = RequesterSignals.of(order, ordersAround(order), trading::levelFor,
				o -> orders.existsByTraderIdAndSymbolAndSideAndStatusNotAndCreatedAtBefore(o.trader().value(),
						o.symbol(), o.side(), OrderStatus.PENDING_APPROVAL, o.createdAt()));
		return new RequesterContext(users.find(order.trader().value()).orElse(null),
				signals.recent().stream().map(trading::view).toList(), signals.averageAmount(), signals.ratio(),
				signals.otherPending().stream().map(o -> trading.view(o).asOther()).toList(), signals.signals());
	}

	/**
	 * The requester's orders that the signals look at: those waiting for approval, the newest others, and those
	 * placed within the split window of this one. Not the whole history, which grows with every order.
	 */
	private List<TradeOrder> ordersAround(TradeOrder order) {
		UUID trader = order.trader().value();
		Instant at = order.createdAt();
		Map<UUID, TradeOrder> byId = new LinkedHashMap<>();
		Stream.of(orders.findByTraderIdAndStatusOrderByCreatedAtDesc(trader, OrderStatus.PENDING_APPROVAL),
				// one more than the signals use, in case this order is among them
				orders.findByTraderIdAndStatusNotOrderByCreatedAtDesc(trader, OrderStatus.PENDING_APPROVAL,
						Limit.of(RequesterSignals.RECENT + 1)),
				orders.findByTraderIdAndCreatedAtBetween(trader, at.minus(RequesterSignals.SPLIT_WINDOW),
						at.plus(RequesterSignals.SPLIT_WINDOW)))
			.flatMap(List::stream)
			.forEach(o -> byId.putIfAbsent(o.id(), o));
		return List.copyOf(byId.values());
	}
}

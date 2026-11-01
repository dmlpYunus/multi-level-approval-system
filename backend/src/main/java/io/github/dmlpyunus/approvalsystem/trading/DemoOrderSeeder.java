package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * Gives the demo traders the settled orders an approver compares a new order with: the last ten each,
 * dated before the day the demo starts. Runs once per trader. Turned off with app.demo.enabled=false.
 */
@Component
@ConditionalOnBooleanProperty(name = "app.demo.enabled", matchIfMissing = true)
class DemoOrderSeeder {

	private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

	/** daysAgo, time, symbol, side, quantity, price, outcome, minutes until it closed. */
	private record Past(int daysAgo, String time, String symbol, OrderSide side, int quantity, String price,
			OrderStatus outcome, int minutes) {
	}

	private static final List<Past> DENIZ = List.of(
			new Past(1, "10:14", "AKBNK", OrderSide.SELL, 4000, "61.25", OrderStatus.EXECUTED, 4),
			new Past(2, "15:02", "EREGL", OrderSide.BUY, 1000, "48.50", OrderStatus.EXECUTED, 7),
			new Past(4, "11:30", "GARAN", OrderSide.BUY, 1200, "60.00", OrderStatus.EXECUTED, 3),
			new Past(7, "16:48", "SISE", OrderSide.SELL, 800, "39.00", OrderStatus.EXPIRED, 45),
			new Past(9, "09:41", "THYAO", OrderSide.BUY, 310, "285.16", OrderStatus.EXECUTED, 12),
			new Past(11, "14:05", "BIMAS", OrderSide.BUY, 15, "560.00", OrderStatus.EXECUTED, 2),
			new Past(14, "11:42", "KCHOL", OrderSide.SELL, 250, "256.00", OrderStatus.REJECTED, 9),
			new Past(16, "10:20", "TUPRS", OrderSide.BUY, 4, "160.00", OrderStatus.EXECUTED, 0),
			new Past(18, "13:15", "ASELS", OrderSide.BUY, 400, "132.50", OrderStatus.EXECUTED, 5),
			new Past(21, "15:55", "GARAN", OrderSide.SELL, 675, "60.00", OrderStatus.CANCELLED, 6));

	private static final List<Past> SELIN = List.of(
			new Past(1, "11:12", "KCHOL", OrderSide.BUY, 1200, "260.00", OrderStatus.REJECTED, 8),
			new Past(1, "13:41", "TUPRS", OrderSide.BUY, 825, "160.00", OrderStatus.EXECUTED, 7),
			new Past(2, "10:05", "GARAN", OrderSide.BUY, 900, "59.40", OrderStatus.EXECUTED, 5),
			new Past(4, "14:20", "SAHOL", OrderSide.BUY, 600, "88.10", OrderStatus.EXECUTED, 6),
			new Past(7, "09:55", "GARAN", OrderSide.SELL, 700, "61.00", OrderStatus.EXECUTED, 4),
			new Past(9, "15:30", "YKBNK", OrderSide.BUY, 2500, "22.80", OrderStatus.EXECUTED, 3),
			new Past(11, "11:05", "GARAN", OrderSide.BUY, 1000, "58.20", OrderStatus.EXECUTED, 5),
			new Past(14, "10:40", "ISCTR", OrderSide.BUY, 3000, "13.90", OrderStatus.EXECUTED, 2),
			new Past(16, "14:10", "GARAN", OrderSide.BUY, 800, "57.75", OrderStatus.EXECUTED, 6),
			new Past(18, "09:35", "AKBNK", OrderSide.SELL, 1000, "60.10", OrderStatus.EXECUTED, 4));

	private final TradeOrderRepository orders;

	private final TradingService trading;

	private final Clock clock;

	DemoOrderSeeder(TradeOrderRepository orders, TradingService trading, Clock clock) {
		this.orders = orders;
		this.trading = trading;
		this.clock = clock;
	}

	@EventListener(ApplicationReadyEvent.class)
	@Transactional
	void seed() {
		seed(DemoUsers.TRADER, DENIZ);
		seed(DemoUsers.TRADER_2, SELIN);
	}

	private void seed(UUID trader, List<Past> history) {
		if (!orders.findByTraderIdOrderByCreatedAtDesc(trader).isEmpty()) {
			return;
		}
		LocalDate today = LocalDate.now(clock.withZone(ISTANBUL));
		for (Past past : history) {
			var created = today.minusDays(past.daysAgo()).atTime(LocalTime.parse(past.time())).atZone(ISTANBUL).toInstant();
			BigDecimal price = new BigDecimal(past.price());
			BigDecimal amount = price.multiply(BigDecimal.valueOf(past.quantity()));
			orders.save(TradeOrder.historical(new UserId(trader), past.symbol(), past.side(), past.quantity(), price,
					trading.levelFor(amount), past.outcome(), created, created.plus(Duration.ofMinutes(past.minutes()))));
		}
	}
}

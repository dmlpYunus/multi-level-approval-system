package io.github.dmlpyunus.approvalsystem.trading;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** What an approver is told about the person behind an order. See docs/business-rules.md, requester context. */
class RequesterSignalsTest {

	static final Instant NOW = Instant.parse("2026-10-31T11:00:00Z");

	final UserId trader = UserId.random();

	final SeverityScale scale = new SeverityScale(java.util.Map.of(0, new BigDecimal("0"), 1, new BigDecimal("1000"),
			2, new BigDecimal("10000"), 3, new BigDecimal("50000"), 4, new BigDecimal("250000"), 5, new BigDecimal("1000000")));

	TradeOrder past(int daysAgo, String symbol, OrderSide side, int quantity, String price, OrderStatus outcome) {
		Instant created = NOW.minus(Duration.ofDays(daysAgo));
		return TradeOrder.historical(trader, symbol, side, quantity, new BigDecimal(price), 0, outcome, created,
				created.plusSeconds(300));
	}

	TradeOrder pending(int minutesAgo, String symbol, OrderSide side, int quantity, String price) {
		TradeOrder order = TradeOrder.place(trader, symbol, side, quantity, new BigDecimal(price),
				NOW.minus(Duration.ofMinutes(minutesAgo)));
		order.submittedForApproval(scale.levelFor(order.amount()), new RequestId(UUID.randomUUID()));
		return order;
	}

	/** What the repository answers: whether the trader has an earlier settled order on the symbol and side. */
	static java.util.function.Predicate<TradeOrder> earlier(List<TradeOrder> all) {
		return order -> all.stream().anyMatch(o -> !o.id().equals(order.id())
				&& o.status() != OrderStatus.PENDING_APPROVAL && o.symbol().equals(order.symbol())
				&& o.side() == order.side() && o.createdAt().isBefore(order.createdAt()));
	}

	List<TradeOrder> history() {
		List<TradeOrder> orders = new ArrayList<>();
		for (int day = 1; day <= 12; day++) {
			orders.add(past(day, "GARAN", OrderSide.BUY, 1000, "50.00", OrderStatus.APPROVED)); // 50,000 each
		}
		return orders;
	}

	@Test
	void aLargeOrderIsFlaggedAgainstTheAverageOfTheLastTen() {
		List<TradeOrder> orders = history();
		TradeOrder order = pending(0, "THYAO", OrderSide.SELL, 1000, "250.00"); // 250,000
		orders.add(0, order);

		RequesterSignals signals = RequesterSignals.of(order, orders, scale::levelFor, earlier(orders));

		assertThat(signals.recent()).hasSize(10).doesNotContain(order);
		assertThat(signals.averageAmount()).isEqualByComparingTo("50000.00");
		assertThat(signals.ratio()).isEqualByComparingTo("5.0");
		assertThat(signals.signals()).extracting(ContextSignal::code)
			.containsExactly("RATIO_HIGH", "FIRST_ON_SYMBOL_SIDE", "ABOVE_LARGEST");
		assertThat(signals.signals().get(2).values()).containsEntry("largest", new BigDecimal("50000.00"));
	}

	@Test
	void anOrderLikeTheOthersIsUsual() {
		List<TradeOrder> orders = history();
		TradeOrder order = pending(0, "GARAN", OrderSide.BUY, 1000, "52.00");
		orders.add(0, order);

		RequesterSignals signals = RequesterSignals.of(order, orders, scale::levelFor, earlier(orders));

		assertThat(signals.signals()).extracting(ContextSignal::code).containsExactly("RATIO_USUAL", "ABOVE_LARGEST");
		assertThat(signals.signals().get(0).tone()).isEqualTo("ok");
	}

	@Test
	void ordersWithinAnHourThatTogetherReachAHigherLevelAreFlaggedAsSplit() {
		List<TradeOrder> orders = history();
		TradeOrder earlier = pending(40, "ASELS", OrderSide.BUY, 2000, "142.30"); // 284,600: level 4
		TradeOrder order = pending(0, "THYAO", OrderSide.SELL, 2500, "285.50"); // 713,750: level 4
		orders.add(0, earlier);
		orders.add(0, order);

		RequesterSignals signals = RequesterSignals.of(order, orders, scale::levelFor, earlier(orders));

		assertThat(signals.otherPending()).containsExactly(earlier);
		assertThat(signals.signals()).filteredOn(s -> s.code().equals("SPLIT_SUSPECT")).singleElement()
			.satisfies(s -> {
				assertThat(s.values()).containsEntry("count", 2);
				assertThat(s.values()).containsEntry("total", new BigDecimal("998350.00"));
				assertThat(s.values()).containsEntry("levelOfTotal", null);
			});
	}

	@Test
	void aSplitIsNamedWithTheHigherLevelWhenTheTotalReachesOne() {
		List<TradeOrder> orders = history();
		TradeOrder earlier = pending(30, "ASELS", OrderSide.BUY, 2000, "142.30"); // 284,600
		TradeOrder order = pending(0, "THYAO", OrderSide.SELL, 3000, "285.50"); // 856,500
		orders.add(0, earlier);
		orders.add(0, order);

		RequesterSignals signals = RequesterSignals.of(order, orders, scale::levelFor, earlier(orders));

		assertThat(signals.signals()).filteredOn(s -> s.code().equals("SPLIT_SUSPECT")).singleElement()
			.satisfies(s -> assertThat(s.values()).containsEntry("levelOfTotal", 5));
	}

	@Test
	void anOrderOverAnHourEarlierIsNoSplit() {
		List<TradeOrder> orders = history();
		orders.add(0, pending(61, "ASELS", OrderSide.BUY, 2000, "142.30"));
		TradeOrder order = pending(0, "THYAO", OrderSide.SELL, 3000, "285.50");
		orders.add(0, order);

		assertThat(RequesterSignals.of(order, orders, scale::levelFor, earlier(orders)).signals())
			.extracting(ContextSignal::code).doesNotContain("SPLIT_SUSPECT");
	}

	@Test
	void aTraderWithoutHistoryHasNoRatio() {
		TradeOrder order = pending(0, "THYAO", OrderSide.SELL, 10, "285.50");

		RequesterSignals signals = RequesterSignals.of(order, List.of(order), scale::levelFor, earlier(List.of(order)));

		assertThat(signals.recent()).isEmpty();
		assertThat(signals.averageAmount()).isNull();
		assertThat(signals.ratio()).isNull();
		assertThat(signals.signals()).isEmpty();
	}

	@Test
	void firstBuyOrderSignalLooksAtAllSettledOrders() {
		// an old settled buy in ASELS, then ten settled orders in other symbols: it is not the first
		List<TradeOrder> orders = history().subList(0, 10);
		orders = new ArrayList<>(orders);
		orders.add(past(200, "ASELS", OrderSide.BUY, 100, "50.00", OrderStatus.EXECUTED));
		TradeOrder order = pending(0, "ASELS", OrderSide.BUY, 100, "50.00");
		orders.add(0, order);

		assertThat(RequesterSignals.of(order, orders, scale::levelFor, earlier(orders)).signals())
			.extracting(ContextSignal::code).doesNotContain("FIRST_ON_SYMBOL_SIDE");

		// with no ASELS buy at all it is
		List<TradeOrder> without = new ArrayList<>(history().subList(0, 10));
		without.add(0, order);
		assertThat(RequesterSignals.of(order, without, scale::levelFor, earlier(without)).signals())
			.extracting(ContextSignal::code).contains("FIRST_ON_SYMBOL_SIDE");
	}
}

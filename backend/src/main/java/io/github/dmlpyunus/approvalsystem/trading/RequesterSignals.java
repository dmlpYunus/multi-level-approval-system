package io.github.dmlpyunus.approvalsystem.trading;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Compares an order with its trader's own history: the last ten settled orders, their average, and the signals
 * an approver should see. See docs/business-rules.md, requester context.
 */
record RequesterSignals(List<TradeOrder> recent, BigDecimal averageAmount, BigDecimal ratio,
		List<TradeOrder> otherPending, List<ContextSignal> signals) {

	static final int RECENT = 10;

	static final BigDecimal HIGH_RATIO = BigDecimal.valueOf(2);

	/** Orders placed this close together are looked at as one, in case a large order was split. */
	static final Duration SPLIT_WINDOW = Duration.ofMinutes(60);

	/**
	 * @param ordersOfTrader every order of the same trader, the order itself included, in any order
	 * @param hasSettledBefore whether the trader has an earlier settled order on the order's symbol and side, whenever
	 * it was placed: the last ten are too few to tell
	 */
	static RequesterSignals of(TradeOrder order, List<TradeOrder> ordersOfTrader, Function<BigDecimal, Integer> levelFor,
			Predicate<TradeOrder> hasSettledBefore) {
		List<TradeOrder> newestFirst = ordersOfTrader.stream()
			.filter(o -> !o.id().equals(order.id()))
			.sorted(Comparator.comparing(TradeOrder::createdAt).reversed())
			.toList();
		List<TradeOrder> recent = newestFirst.stream()
			.filter(o -> o.status() != OrderStatus.PENDING_APPROVAL)
			.limit(RECENT)
			.toList();
		List<TradeOrder> otherPending = newestFirst.stream()
			.filter(o -> o.status() == OrderStatus.PENDING_APPROVAL)
			.toList();

		List<ContextSignal> signals = new ArrayList<>();
		BigDecimal average = null;
		BigDecimal ratio = null;
		if (!recent.isEmpty()) {
			average = recent.stream().map(TradeOrder::amount).reduce(BigDecimal.ZERO, BigDecimal::add)
				.divide(BigDecimal.valueOf(recent.size()), 2, RoundingMode.HALF_UP);
			ratio = order.amount().divide(average, 2, RoundingMode.HALF_UP);
			signals.add(ratio.compareTo(HIGH_RATIO) >= 0
					? warn("RATIO_HIGH", "ratio", ratio, "average", average)
					: new ContextSignal("RATIO_USUAL", "ok", Map.of("ratio", ratio)));
			if (!hasSettledBefore.test(order)) {
				signals.add(warn("FIRST_ON_SYMBOL_SIDE", "symbol", order.symbol(), "side", order.side()));
			}
			BigDecimal largest = recent.stream().map(TradeOrder::amount).max(Comparator.naturalOrder()).orElseThrow();
			if (order.amount().compareTo(largest) > 0) {
				signals.add(warn("ABOVE_LARGEST", "largest", largest.setScale(2, RoundingMode.HALF_UP)));
			}
		}

		List<TradeOrder> together = new ArrayList<>(newestFirst.stream()
			.filter(o -> Duration.between(o.createdAt(), order.createdAt()).abs().compareTo(SPLIT_WINDOW) <= 0)
			.toList());
		if (!together.isEmpty()) {
			together.add(order);
			BigDecimal total = together.stream().map(TradeOrder::amount).reduce(BigDecimal.ZERO, BigDecimal::add)
				.setScale(2, RoundingMode.HALF_UP);
			int highestAlone = together.stream().mapToInt(o -> levelFor.apply(o.amount())).max().orElseThrow();
			int levelOfTotal = levelFor.apply(total);
			Map<String, Object> values = new HashMap<>();
			values.put("count", together.size());
			values.put("total", total);
			values.put("levelOfTotal", levelOfTotal > highestAlone ? levelOfTotal : null);
			signals.add(new ContextSignal("SPLIT_SUSPECT", "warn", values));
		}
		return new RequesterSignals(recent, average, ratio, otherPending, List.copyOf(signals));
	}

	private static ContextSignal warn(String code, Object... namesAndValues) {
		Map<String, Object> values = new HashMap<>();
		for (int i = 0; i < namesAndValues.length; i += 2) {
			values.put((String) namesAndValues[i], namesAndValues[i + 1]);
		}
		return new ContextSignal(code, "warn", values);
	}
}

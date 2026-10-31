package io.github.dmlpyunus.approvalsystem.trading;

import java.math.BigDecimal;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/** Turns an order amount into a severity level. */
class SeverityScale {

	/** Level by the smallest amount that reaches it. */
	private final NavigableMap<BigDecimal, Integer> levelsByMinimum = new TreeMap<>();

	/** @param minimumAmounts the smallest amount of each level; level 0 starts at 0 */
	SeverityScale(Map<Integer, BigDecimal> minimumAmounts) {
		BigDecimal levelZero = minimumAmounts.get(0);
		if (levelZero == null || levelZero.signum() != 0) {
			throw new IllegalArgumentException("Level 0 must start at amount 0");
		}
		minimumAmounts.forEach((level, minimum) -> levelsByMinimum.put(minimum, level));
	}

	int levelFor(BigDecimal amount) {
		return levelsByMinimum.floorEntry(amount).getValue();
	}
}

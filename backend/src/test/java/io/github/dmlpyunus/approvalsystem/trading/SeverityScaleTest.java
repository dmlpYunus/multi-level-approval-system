package io.github.dmlpyunus.approvalsystem.trading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.Map;

/** Default amounts of docs/business-rules.md section 10. */
class SeverityScaleTest {

	final SeverityScale scale = new SeverityScale(Map.of(
			0, new BigDecimal("0"),
			1, new BigDecimal("1000"),
			2, new BigDecimal("10000"),
			3, new BigDecimal("50000"),
			4, new BigDecimal("250000"),
			5, new BigDecimal("1000000")));

	@ParameterizedTest(name = "{0} TL is level {1}")
	@CsvSource({
			"0.01, 0",
			"999.99, 0",
			"1000.00, 1",
			"9999.99, 1",
			"10000, 2",
			"249999.99, 3",
			"250000, 4",
			"1000000, 5",
			"75000000, 5" })
	void levelFollowsTheAmount(BigDecimal amount, int level) {
		assertThat(scale.levelFor(amount)).isEqualTo(level);
	}

	@Test
	void withoutARequestTheComputedLevelIsUsed() {
		assertThat(scale.resolve(new BigDecimal("20000"), null)).isEqualTo(2);
	}

	@Test
	void traderMayRaiseTheLevel() {
		assertThat(scale.resolve(new BigDecimal("20000"), 4)).isEqualTo(4);
	}

	@Test
	void traderMayNotLowerTheLevel() {
		assertThatIllegalArgumentException().isThrownBy(() -> scale.resolve(new BigDecimal("20000"), 1));
	}

	@Test
	void traderMayNotRaiseBeyondTheHighestLevel() {
		assertThatIllegalArgumentException().isThrownBy(() -> scale.resolve(new BigDecimal("20000"), 6));
	}

	@Test
	void levelZeroMustStartAtZero() {
		assertThatIllegalArgumentException()
			.isThrownBy(() -> new SeverityScale(Map.of(0, new BigDecimal("5"), 1, new BigDecimal("1000"))));
	}
}

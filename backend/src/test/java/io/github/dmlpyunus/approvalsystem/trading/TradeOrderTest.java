package io.github.dmlpyunus.approvalsystem.trading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import io.github.dmlpyunus.approvalsystem.approval.UserId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;

class TradeOrderTest {

	static final Instant NOW = Instant.parse("2026-01-01T10:00:00Z");
	final UserId trader = UserId.random();

	TradeOrder order(int quantity, String price) {
		return TradeOrder.place(trader, "THYAO", OrderSide.BUY, quantity, new BigDecimal(price), NOW);
	}

	@Test
	void amountIsQuantityTimesPrice() {
		assertThat(order(150, "42.50").amount()).isEqualByComparingTo("6375.00");
	}

	@Test
	void aNewOrderWaitsForApproval() {
		assertThat(order(1, "10").status()).isEqualTo(OrderStatus.PENDING_APPROVAL);
	}

	@Test
	void quantityMustBePositive() {
		assertThatIllegalArgumentException().isThrownBy(() -> order(0, "10"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "-1", "10.001" })
	void priceMustBePositiveWithAtMostTwoDecimals(String price) {
		assertThatIllegalArgumentException().isThrownBy(() -> order(1, price));
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "th", "THYAO1", "TOOLONGX" })
	void symbolMustBeThreeToSixCapitalLetters(String symbol) {
		assertThatIllegalArgumentException().isThrownBy(
				() -> TradeOrder.place(trader, symbol, OrderSide.SELL, 1, BigDecimal.TEN, NOW));
	}

	@Test
	void followsTheApprovalOutcome() {
		TradeOrder approved = order(1, "10");
		approved.approved();
		assertThat(approved.status()).isEqualTo(OrderStatus.APPROVED);

		TradeOrder rejected = order(1, "10");
		rejected.rejected();
		assertThat(rejected.status()).isEqualTo(OrderStatus.REJECTED);

		TradeOrder expired = order(1, "10");
		expired.expired();
		assertThat(expired.status()).isEqualTo(OrderStatus.EXPIRED);

		TradeOrder cancelled = order(1, "10");
		cancelled.cancelled();
		assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
	}

	@Test
	void theSameOutcomeDeliveredTwiceIsIgnored() {
		TradeOrder order = order(1, "10");
		order.approved();

		order.approved();

		assertThat(order.status()).isEqualTo(OrderStatus.APPROVED);
	}

	@Test
	void aDifferentOutcomeAfterTheFirstIsRefused() {
		TradeOrder order = order(1, "10");
		order.approved();

		assertThatIllegalStateException().isThrownBy(order::rejected);
	}
}

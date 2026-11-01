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
	static final Instant LATER = NOW.plusSeconds(240);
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
		approved.approved(LATER);
		assertThat(approved.status()).isEqualTo(OrderStatus.APPROVED);

		TradeOrder rejected = order(1, "10");
		rejected.rejected(LATER);
		assertThat(rejected.status()).isEqualTo(OrderStatus.REJECTED);

		TradeOrder expired = order(1, "10");
		expired.expired(LATER);
		assertThat(expired.status()).isEqualTo(OrderStatus.EXPIRED);

		TradeOrder cancelled = order(1, "10");
		cancelled.cancelled(LATER);
		assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
	}

	@Test
	void settlingRecordsTheCloseTime() {
		TradeOrder order = order(1, "10");
		assertThat(order.closedAt()).isNull();

		order.approved(LATER);

		assertThat(order.closedAt()).isEqualTo(LATER);
	}

	@Test
	void aHistoricalOrderIsAlreadyClosed() {
		TradeOrder order = TradeOrder.historical(trader, "KCHOL", OrderSide.SELL, 250, new BigDecimal("256.00"), 3,
				OrderStatus.REJECTED, NOW, LATER);

		assertThat(order.status()).isEqualTo(OrderStatus.REJECTED);
		assertThat(order.amount()).isEqualByComparingTo("64000.00");
		assertThat(order.level()).isEqualTo(3);
		assertThat(order.createdAt()).isEqualTo(NOW);
		assertThat(order.closedAt()).isEqualTo(LATER);
	}

	@Test
	void theSameOutcomeDeliveredTwiceIsIgnored() {
		TradeOrder order = order(1, "10");
		assertThat(order.approved(LATER)).isTrue();

		assertThat(order.approved(LATER.plusSeconds(5))).isFalse();

		assertThat(order.status()).isEqualTo(OrderStatus.APPROVED);
		assertThat(order.closedAt()).isEqualTo(LATER);
	}

	@Test
	void aDifferentOutcomeAfterTheFirstIsRefused() {
		TradeOrder order = order(1, "10");
		order.approved(LATER);

		assertThatIllegalStateException().isThrownBy(() -> order.rejected(LATER));
	}

	@Test
	void anApprovedOrderIsExecutedOrNotByTheExchange() {
		TradeOrder executed = order(1, "10");
		executed.approved(LATER);
		assertThat(executed.executed()).isTrue();
		assertThat(executed.status()).isEqualTo(OrderStatus.EXECUTED);

		TradeOrder notExecuted = order(1, "10");
		notExecuted.approved(LATER);
		assertThat(notExecuted.notExecuted()).isTrue();
		assertThat(notExecuted.status()).isEqualTo(OrderStatus.FAILED);
	}

	@Test
	void theExchangesAnswerDeliveredTwiceIsIgnored() {
		TradeOrder order = order(1, "10");
		order.approved(LATER);
		order.executed();

		assertThat(order.executed()).isFalse();
		assertThat(order.status()).isEqualTo(OrderStatus.EXECUTED);
	}

	@Test
	void onlyAnApprovedOrderGoesToTheExchange() {
		TradeOrder pending = order(1, "10");
		assertThatIllegalStateException().isThrownBy(pending::executed);

		TradeOrder rejected = order(1, "10");
		rejected.rejected(LATER);
		assertThatIllegalStateException().isThrownBy(rejected::notExecuted);
	}

	@Test
	void aLateFillCorrectsAnOrderReportedAsNotExecuted() {
		TradeOrder order = order(1, "10");
		order.approved(LATER);
		order.notExecuted();

		assertThat(order.executed()).isTrue();
		assertThat(order.status()).isEqualTo(OrderStatus.EXECUTED);
	}

	@Test
	void aLateReportDoesNotUndoAnExecution() {
		TradeOrder order = order(1, "10");
		order.approved(LATER);
		order.executed();

		assertThat(order.notExecuted()).isFalse();
		assertThat(order.status()).isEqualTo(OrderStatus.EXECUTED);
	}

	@Test
	void theApprovalDeliveredAgainAfterTheExchangeAnsweredIsIgnored() {
		TradeOrder order = order(1, "10");
		order.approved(LATER);
		order.executed();

		assertThat(order.approved(LATER.plusSeconds(5))).isFalse();
		assertThat(order.status()).isEqualTo(OrderStatus.EXECUTED);
	}

	@Test
	void anExecutedOrderKeepsTheTimeItsApprovalClosed() {
		TradeOrder order = order(1, "10");
		order.approved(LATER);

		order.executed();

		assertThat(order.closedAt()).isEqualTo(LATER);
	}
}

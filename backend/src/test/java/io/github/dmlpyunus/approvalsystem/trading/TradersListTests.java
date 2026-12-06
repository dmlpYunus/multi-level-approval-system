package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.ApplicationModuleTest.BootstrapMode;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

/**
 * A trader's list is read in two queries, the orders that wait for approval and the latest others, and an order may
 * settle between the two. Both read the database as it was at the first, so such an order is listed once.
 */
@ApplicationModuleTest(mode = BootstrapMode.DIRECT_DEPENDENCIES, extraIncludes = { "policy", "secrets" })
@Import({ TestcontainersConfiguration.class, TradingFlowTests.Approvers.class, TradersListTests.SettlingOrders.class })
class TradersListTests {

	@Autowired TradingService trading;
	@Autowired SettlingOrders settling;

	@Test
	void anOrderThatSettlesWhileTheListIsReadIsListedOnce() {
		UserId trader = UserId.random();
		// 500 x 40.00 = 20,000 TL: level 2, so it waits for an approver until the test settles it
		OrderView order = trading.placeOrder(trader, TradingFlowTests.buy(500, "40.00"));

		settling.settleAfterThePendingOnesAreRead(order.id());

		assertThat(trading.ordersOf(trader)).extracting(OrderView::id).containsExactly(order.id());
	}

	/**
	 * Hands the trading module the real repository, except that it settles an order, in a transaction of its own that
	 * commits at once, right after the orders that wait have been read.
	 */
	@TestConfiguration(proxyBeanMethods = false)
	static class SettlingOrders {

		private final AtomicReference<UUID> toSettle = new AtomicReference<>();

		void settleAfterThePendingOnesAreRead(UUID orderId) {
			toSettle.set(orderId);
		}

		@Bean
		@Primary
		TradeOrderRepository settlingOrders(@Qualifier("tradeOrderRepository") TradeOrderRepository orders,
				JdbcTemplate jdbc, PlatformTransactionManager transactions) {
			TransactionTemplate apart = new TransactionTemplate(transactions);
			apart.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
			TradeOrderRepository settling = mock(TradeOrderRepository.class, delegatesTo(orders));
			doAnswer(call -> {
				Object pending = delegatesTo(orders).answer(call);
				UUID orderId = toSettle.getAndSet(null);
				if (orderId != null) {
					apart.executeWithoutResult(status -> jdbc.update(
							"UPDATE trade_order SET status = 'EXECUTED', closed_at = now() WHERE id = ?", orderId));
				}
				return pending;
			}).when(settling).findByTraderIdAndStatusOrderByCreatedAtDesc(any(), any());
			return settling;
		}
	}
}

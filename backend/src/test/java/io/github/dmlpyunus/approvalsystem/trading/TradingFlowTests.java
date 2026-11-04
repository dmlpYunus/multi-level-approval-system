package io.github.dmlpyunus.approvalsystem.trading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalView;
import io.github.dmlpyunus.approvalsystem.approval.ApproverDirectory;
import io.github.dmlpyunus.approvalsystem.approval.Detail;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.execution.ExecutionEvents.OrderExecuted;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents.OrderApproved;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents.OrderPlaced;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents.OrderStatusChanged;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.ApplicationModuleTest.BootstrapMode;
import org.springframework.modulith.test.Scenario;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * An order travels through the approval engine and back, with the real severity policies
 * (levels 0-5 from the policy module) and a fixed set of approvers.
 */
@ApplicationModuleTest(mode = BootstrapMode.DIRECT_DEPENDENCIES, extraIncludes = { "policy", "secrets" })
@Import({ TestcontainersConfiguration.class, TradingFlowTests.Approvers.class })
class TradingFlowTests {

	static final UserId ALICE = UserId.random();
	static final UserId BOB = UserId.random();

	@Autowired TradingService trading;
	@Autowired ApprovalService approvals;

	final UserId trader = UserId.random();

	@Test
	void smallOrdersPassWithoutApproval(Scenario scenario) {
		AtomicReference<OrderView> placed = new AtomicReference<>();

		scenario.stimulate(() -> placed.set(trading.placeOrder(trader, buy(10, "42.50"))))
			.andWaitForStateChange(() -> trading.find(placed.get().id()).status(), OrderStatus.APPROVED::equals)
			.andVerify(status -> assertThat(status).isEqualTo(OrderStatus.APPROVED));
	}

	@Test
	void aTradersListHoldsTheirPendingOrdersAndTheTenLatestOthers() {
		for (int i = 0; i < 12; i++) {
			trading.placeOrder(trader, buy(10, "42.50"));
		}
		await().atMost(Duration.ofSeconds(30)).until(() -> trading.ordersOf(trader).stream()
			.noneMatch(order -> order.status() == OrderStatus.PENDING_APPROVAL));
		OrderView pending = trading.placeOrder(trader, buy(500, "40.00"));

		List<OrderView> list = trading.ordersOf(trader);

		assertThat(list).hasSize(11);
		assertThat(list.getFirst().id()).isEqualTo(pending.id());
		assertThat(list).isSortedAccordingTo(Comparator.comparing(OrderView::createdAt).reversed());
	}

	@Test
	void largerOrdersWaitForTheirApprovers(Scenario scenario) {
		// 500 x 40.00 = 20,000 TL: level 2, one approval within 45 minutes
		OrderView order = trading.placeOrder(trader, buy(500, "40.00"));

		assertThat(order.level()).isEqualTo(2);
		assertThat(order.amount()).isEqualByComparingTo("20000");
		assertThat(order.status()).isEqualTo(OrderStatus.PENDING_APPROVAL);

		scenario.stimulate(() -> approvals.approve(new RequestId(order.approvalRequestId()), ALICE))
			.andWaitForStateChange(() -> trading.find(order.id()).status(), OrderStatus.APPROVED::equals)
			.andVerify(status -> assertThat(status).isEqualTo(OrderStatus.APPROVED));
	}

	@Test
	void anOrderAsksForApprovalWithItsOwnTitleAndDetails() {
		// a trader of its own: this order stays pending, and the shared trader's list must not show it
		OrderView order = trading.placeOrder(UserId.random(), buy(1000, "60.00"));

		ApprovalView request = approvals.view(new RequestId(order.approvalRequestId()));

		assertThat(request.title()).isEqualTo("THYAO BUY 1000 @ 60.00");
		assertThat(request.details()).containsExactly(
				new Detail("Symbol", "THYAO"),
				new Detail("Side", "BUY"),
				new Detail("Quantity", "1000"),
				new Detail("Price", "60.00"),
				new Detail("Amount", "60000.00"));
	}

	@ParameterizedTest
	@CsvSource({ "42.5, 42.50, 425.00", "60, 60.00, 600.00", "60.000, 60.00, 600.00" })
	void thePriceAndAmountAreWrittenWithTwoDecimals(String typedPrice, String price, String amount) {
		// a trader of its own, like in the test above
		OrderView order = trading.placeOrder(UserId.random(), buy(10, typedPrice));

		ApprovalView request = approvals.view(new RequestId(order.approvalRequestId()));

		assertThat(request.title()).isEqualTo("THYAO BUY 10 @ " + price);
		assertThat(request.details()).contains(new Detail("Price", price), new Detail("Amount", amount));
	}

	@Test
	void rejectedOrdersAreRejected(Scenario scenario) {
		// Level 3 needs 2 of the 2 approvers, so one rejection makes approval impossible
		OrderView order = trading.placeOrder(trader, buy(1000, "60.00"));
		assertThat(order.level()).isEqualTo(3);

		scenario.stimulate(() -> approvals.reject(new RequestId(order.approvalRequestId()), BOB))
			.andWaitForStateChange(() -> trading.find(order.id()).status(), OrderStatus.REJECTED::equals)
			.andVerify(status -> assertThat(status).isEqualTo(OrderStatus.REJECTED));
	}

	@Test
	void tradersCanCancelWhileWaiting(Scenario scenario) {
		OrderView order = trading.placeOrder(trader, buy(500, "40.00"));

		scenario.stimulate(() -> trading.cancel(order.id(), trader))
			.andWaitForStateChange(() -> trading.find(order.id()).status(), OrderStatus.CANCELLED::equals)
			.andVerify(status -> assertThat(status).isEqualTo(OrderStatus.CANCELLED));
	}

	@Test
	void aPlacedOrderIsAnnouncedToItsTrader(Scenario scenario) {
		AtomicReference<OrderView> placed = new AtomicReference<>();

		scenario.stimulate(() -> placed.set(trading.placeOrder(trader, buy(500, "40.00"))))
			.andWaitForEventOfType(OrderPlaced.class)
			.matching(event -> event.trader().equals(trader))
			.toArriveAndVerify(event -> assertThat(event.orderId()).isEqualTo(placed.get().id()));
	}

	@Test
	void aSettledOrderIsAnnouncedToItsTrader(Scenario scenario) {
		OrderView order = trading.placeOrder(trader, buy(500, "40.00"));

		scenario.stimulate(() -> approvals.approve(new RequestId(order.approvalRequestId()), ALICE))
			.andWaitForEventOfType(OrderStatusChanged.class)
			.matching(event -> event.orderId().equals(order.id()))
			.toArriveAndVerify(event -> {
				assertThat(event.trader()).isEqualTo(trader);
				assertThat(event.status()).isEqualTo(OrderStatus.APPROVED);
			});
	}

	@Test
	void anApprovedOrderGoesToTheExchangeWithWhatItNeeds(Scenario scenario) {
		OrderView order = trading.placeOrder(trader, buy(500, "40.00"));

		scenario.stimulate(() -> approvals.approve(new RequestId(order.approvalRequestId()), ALICE))
			.andWaitForEventOfType(OrderApproved.class)
			.matching(event -> event.orderId().equals(order.id()))
			.toArriveAndVerify(event -> {
				assertThat(event.symbol()).isEqualTo("THYAO");
				assertThat(event.side()).isEqualTo(OrderSide.BUY);
				assertThat(event.quantity()).isEqualTo(500);
				assertThat(event.price()).isEqualByComparingTo("40.00");
			});
	}

	@Test
	void theExchangesAnswerIsRecorded(Scenario scenario) {
		AtomicReference<OrderView> placed = new AtomicReference<>();
		scenario.stimulate(() -> placed.set(trading.placeOrder(trader, buy(10, "42.50"))))
			.andWaitForStateChange(() -> trading.find(placed.get().id()).status(), OrderStatus.APPROVED::equals);

		scenario.publish(new OrderExecuted(placed.get().id(), "X42", Instant.now()))
			.andWaitForStateChange(() -> trading.find(placed.get().id()).status(), OrderStatus.EXECUTED::equals)
			.andVerifyEvents(events -> assertThat(events.ofType(OrderStatusChanged.class)
				.matching(OrderStatusChanged::orderId, placed.get().id()::equals)
				.matching(OrderStatusChanged::status, OrderStatus.EXECUTED::equals)).hasSize(1));
	}

	@Test
	void aPendingOrderKnowsItsDeadline() {
		OrderView order = trading.placeOrder(trader, buy(500, "40.00"));

		assertThat(order.decideBy()).isAfter(order.createdAt());
	}

	@Test
	void aDecidedOrderHasNoDeadline(Scenario scenario) {
		AtomicReference<OrderView> placed = new AtomicReference<>();

		scenario.stimulate(() -> placed.set(trading.placeOrder(trader, buy(10, "42.50"))))
			.andWaitForStateChange(() -> trading.find(placed.get().id()), order -> order.status() == OrderStatus.APPROVED)
			.andVerify(order -> assertThat(order.decideBy()).isNull());
	}

	@Test
	void ordersAreListedForTheirTrader() {
		UserId newTrader = UserId.random();
		OrderView mine = trading.placeOrder(newTrader, buy(1, "10.00"));
		trading.placeOrder(UserId.random(), buy(1, "10.00"));

		assertThat(trading.ordersOf(newTrader)).extracting(OrderView::id).containsExactly(mine.id());
	}

	static PlaceOrder buy(int quantity, String price) {
		return new PlaceOrder("THYAO", OrderSide.BUY, quantity, new BigDecimal(price));
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class Approvers {

		/** Wins over the identity module's directory, which this test also loads. */
		@Bean
		@Primary
		ApproverDirectory approverDirectory() {
			return level -> Set.of(ALICE, BOB);
		}
	}
}

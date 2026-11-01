package io.github.dmlpyunus.approvalsystem.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import io.github.dmlpyunus.approvalsystem.trading.OrderSide;
import io.github.dmlpyunus.approvalsystem.trading.OrderStatus;
import io.github.dmlpyunus.approvalsystem.trading.OrderView;
import io.github.dmlpyunus.approvalsystem.trading.PlaceOrder;
import io.github.dmlpyunus.approvalsystem.trading.TradingService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Approved orders travel through Kafka to the exchange and back, with an exchange whose answers the test decides.
 * Its consumers would also execute the orders of tests that run after it, so they stop when it ends. The context
 * itself stays open: closing it would stop the containers every test shares.
 */
@SpringBootTest(properties = { "app.execution.enabled=true", "app.execution.attempts=3", "app.execution.first-retry=100ms" })
@Import({ TestcontainersConfiguration.class, ExecutionFlowTests.Scripted.class })
class ExecutionFlowTests {

	static final UserId TRADER = new UserId(DemoUsers.TRADER);
	static final Duration PATIENCE = Duration.ofSeconds(30);

	@Autowired TradingService trading;
	@Autowired ScriptedExchange exchange;

	@Test
	void anApprovedOrderIsExecuted() {
		OrderView order = trading.placeOrder(TRADER, small("THYAO"));

		awaitStatus(order, OrderStatus.EXECUTED);
		assertThat(exchange.attempts(order.id())).isEqualTo(1);
	}

	@Test
	void anExchangeThatDoesNotAnswerIsTriedAgainLater() {
		OrderView order = trading.placeOrder(TRADER, small("FLAKY"));

		awaitStatus(order, OrderStatus.EXECUTED);
		assertThat(exchange.attempts(order.id())).isEqualTo(3);
	}

	@Test
	void anOrderTheExchangeRefusesIsNotTriedAgain() {
		OrderView order = trading.placeOrder(TRADER, small("NOPEX"));

		awaitStatus(order, OrderStatus.FAILED);
		assertThat(exchange.attempts(order.id())).isEqualTo(1);
	}

	@Test
	void anOrderWhoseAnswersWereAllLostIsAskedAboutBeforeGivingUp() {
		OrderView order = trading.placeOrder(TRADER, small("LOSTX"));

		awaitStatus(order, OrderStatus.EXECUTED);
		assertThat(exchange.attempts(order.id())).isEqualTo(3);
	}

	@Test
	void anOrderThatNeverGetsThroughEndsOnTheDeadLetterTopic() {
		OrderView order = trading.placeOrder(TRADER, small("DOWNX"));

		awaitStatus(order, OrderStatus.FAILED);
		assertThat(exchange.attempts(order.id())).isEqualTo(3);
	}

	@AfterAll
	static void stopReading(@Autowired KafkaListenerEndpointRegistry listeners) {
		listeners.stop();
	}

	private void awaitStatus(OrderView order, OrderStatus status) {
		await().atMost(PATIENCE).until(() -> trading.find(order.id()).status() == status);
	}

	/** 10 x 40.00 = 400 TL: level 0, approved as soon as it is placed. */
	static PlaceOrder small(String symbol) {
		return new PlaceOrder(symbol, OrderSide.BUY, 10, new BigDecimal("40.00"));
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class Scripted {

		@Bean
		@Primary
		ScriptedExchange scriptedExchange() {
			return new ScriptedExchange();
		}
	}

	/**
	 * NOPEX is refused, DOWNX cannot be reached, FLAKY answers on the third attempt, and LOSTX is executed but every
	 * answer is lost; anything else is executed at once.
	 */
	static class ScriptedExchange implements Exchange {

		private final Map<UUID, AtomicInteger> attempts = new ConcurrentHashMap<>();
		private final Map<UUID, String> symbols = new ConcurrentHashMap<>();

		@Override
		public String execute(ExchangeOrder order) {
			symbols.put(order.orderId(), order.symbol());
			int attempt = attempts.computeIfAbsent(order.orderId(), id -> new AtomicInteger()).incrementAndGet();
			return switch (order.symbol()) {
				case "NOPEX" -> throw new ExchangeRejected("unknown symbol NOPEX");
				case "DOWNX" -> throw new ExchangeUnavailable("no answer");
				case "LOSTX" -> throw new ExchangeUnavailable("the answer was lost");
				case "FLAKY" -> {
					if (attempt < 3) {
						throw new ExchangeUnavailable("no answer");
					}
					yield "X" + attempt;
				}
				default -> "X1";
			};
		}

		@Override
		public Optional<String> executionOf(UUID orderId) {
			String symbol = symbols.get(orderId);
			if ("DOWNX".equals(symbol)) {
				throw new ExchangeUnavailable("no answer");
			}
			return "LOSTX".equals(symbol) ? Optional.of("X-LOST") : Optional.empty();
		}

		int attempts(UUID orderId) {
			AtomicInteger count = attempts.get(orderId);
			return count == null ? 0 : count.get();
		}
	}
}

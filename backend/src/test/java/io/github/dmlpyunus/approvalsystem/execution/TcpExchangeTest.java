package io.github.dmlpyunus.approvalsystem.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/** The exchange's protocol, against a stand-in that answers each line as a test tells it to. */
class TcpExchangeTest {

	static final ExchangeOrder ORDER = new ExchangeOrder(UUID.fromString("7f246773-1eef-460f-a048-358497c8d6a3"),
			"THYAO", "BUY", 1000, new BigDecimal("60.00"));

	static TcpExchange exchangeAt(int port) {
		return new TcpExchange("localhost", port, Duration.ofMillis(500));
	}

	@Test
	void sendsTheOrderOnOneLineAndReturnsTheExecutionReference() throws IOException {
		try (StandIn exchange = new StandIn(line -> "FILLED|" + ORDER.orderId() + "|X1")) {
			assertThat(exchangeAt(exchange.port()).execute(ORDER)).isEqualTo("X1");
			assertThat(exchange.received).containsExactly("NEW|" + ORDER.orderId() + "|THYAO|BUY|1000|60.00");
		}
	}

	@Test
	void aRefusalIsNotWorthRepeating() throws IOException {
		try (StandIn exchange = new StandIn(line -> "REJECTED|" + ORDER.orderId() + "|unknown symbol THYAO")) {
			assertThatThrownBy(() -> exchangeAt(exchange.port()).execute(ORDER))
				.isInstanceOf(ExchangeRejected.class).hasMessage("unknown symbol THYAO");
		}
	}

	@Test
	void noAnswerIsWorthTryingAgain() throws IOException {
		try (StandIn exchange = new StandIn(line -> null)) {
			assertThatThrownBy(() -> exchangeAt(exchange.port()).execute(ORDER)).isInstanceOf(ExchangeUnavailable.class);
		}
	}

	@Test
	void aSilentExchangeTimesOut() throws IOException {
		try (StandIn exchange = new StandIn(line -> {
			sleep(Duration.ofSeconds(2));
			return "FILLED|" + ORDER.orderId() + "|X1";
		})) {
			assertThatThrownBy(() -> exchangeAt(exchange.port()).execute(ORDER)).isInstanceOf(ExchangeUnavailable.class);
		}
	}

	@Test
	void anExchangeThatIsDownCannotBeReached() throws IOException {
		int port;
		try (ServerSocket closed = new ServerSocket(0)) {
			port = closed.getLocalPort();
		}

		assertThatThrownBy(() -> exchangeAt(port).execute(ORDER)).isInstanceOf(ExchangeUnavailable.class);
	}

	@Test
	void anAnswerAboutAnotherOrderIsNotTrusted() throws IOException {
		try (StandIn exchange = new StandIn(line -> "FILLED|" + UUID.randomUUID() + "|X1")) {
			assertThatThrownBy(() -> exchangeAt(exchange.port()).execute(ORDER)).isInstanceOf(ExchangeUnavailable.class);
		}
	}

	@Test
	void asksWhatBecameOfAnOrder() throws IOException {
		try (StandIn exchange = new StandIn(line -> "FILLED|" + ORDER.orderId() + "|X1")) {
			assertThat(exchangeAt(exchange.port()).executionOf(ORDER.orderId())).contains("X1");
			assertThat(exchange.received).containsExactly("STATUS|" + ORDER.orderId());
		}
	}

	@Test
	void anOrderTheExchangeNeverReceivedOrRefusedWasNotExecuted() throws IOException {
		try (StandIn never = new StandIn(line -> "UNKNOWN|" + ORDER.orderId() + "|never received");
				StandIn refused = new StandIn(line -> "REJECTED|" + ORDER.orderId() + "|unknown symbol THYAO")) {
			assertThat(exchangeAt(never.port()).executionOf(ORDER.orderId())).isEmpty();
			assertThat(exchangeAt(refused.port()).executionOf(ORDER.orderId())).isEmpty();
		}
	}

	static void sleep(Duration duration) {
		try {
			Thread.sleep(duration);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** Reads one line per connection and writes back what {@code answer} returns; null closes without an answer. */
	static final class StandIn implements AutoCloseable {

		final List<String> received = new CopyOnWriteArrayList<>();
		private final ServerSocket server;

		StandIn(Function<String, String> answer) throws IOException {
			server = new ServerSocket(0);
			Thread.ofVirtual().start(() -> {
				while (!server.isClosed()) {
					try (Socket socket = server.accept();
							BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
							Writer out = new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8)) {
						String line = in.readLine();
						received.add(line);
						String reply = answer.apply(line);
						if (reply != null) {
							out.write(reply + "\n");
							out.flush();
						}
					}
					catch (IOException e) {
						// closed by the test
					}
				}
			});
		}

		int port() {
			return server.getLocalPort();
		}

		@Override
		public void close() throws IOException {
			server.close();
		}
	}
}

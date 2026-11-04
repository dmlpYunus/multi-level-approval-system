package io.github.dmlpyunus.approvalsystem.integration;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A webhook receiver for tests, on a port of its own. It keeps every call it gets and answers as it was told to:
 * with a status, after a pause, or with a status and a body it never finishes. Every call is answered on a thread
 * of its own, so a receiver that hangs does not stop the next call from being kept. Closing the receiver ends the
 * answers that are still held back.
 */
final class WebhookReceiver implements AutoCloseable {

	/** What one call carried. */
	record Call(String id, String timestamp, String signature, String contentType, String body) {
	}

	/** How a call is answered. {@code number} counts the calls from 0. */
	@FunctionalInterface
	private interface Answer {

		void to(HttpExchange exchange, int number) throws IOException, InterruptedException;
	}

	private final List<Call> calls = new CopyOnWriteArrayList<>();
	private final AtomicInteger numbered = new AtomicInteger();
	private final ExecutorService handlers = Executors.newVirtualThreadPerTaskExecutor();
	private final HttpServer server;

	private WebhookReceiver(Answer answer) throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
		server.setExecutor(handlers);
		server.createContext("/hooks/approval", exchange -> {
			try (exchange) {
				int number = numbered.getAndIncrement();
				calls.add(new Call(exchange.getRequestHeaders().getFirst("webhook-id"),
						exchange.getRequestHeaders().getFirst("webhook-timestamp"),
						exchange.getRequestHeaders().getFirst("webhook-signature"),
						exchange.getRequestHeaders().getFirst("Content-Type"),
						new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
				answer.to(exchange, number);
			}
			catch (InterruptedException e) {
				// closed by the test while the answer was held back
				Thread.currentThread().interrupt();
			}
		});
		server.start();
	}

	/** Answers the calls at once with the next of {@code statuses}, the last one for every call after them. */
	static WebhookReceiver answering(int... statuses) throws IOException {
		return new WebhookReceiver((exchange, number) -> exchange
			.sendResponseHeaders(statuses[Math.min(number, statuses.length - 1)], -1));
	}

	/** Answers 204, but only after {@code pause}. */
	static WebhookReceiver hangingFor(Duration pause) throws IOException {
		return hangingUntil(new CountDownLatch(1), pause);
	}

	/** Answers 204, but only when {@code release} is counted down, or after {@code atMost} if that never happens. */
	static WebhookReceiver hangingUntil(CountDownLatch release, Duration atMost) throws IOException {
		return new WebhookReceiver((exchange, number) -> {
			release.await(atMost.toMillis(), TimeUnit.MILLISECONDS);
			exchange.sendResponseHeaders(204, -1);
		});
	}

	/** Answers 200 with a body of 10 bytes, sends 2 of them, and holds back the rest for {@code pause}. */
	static WebhookReceiver stallingInTheBodyFor(Duration pause) throws IOException {
		return new WebhookReceiver((exchange, number) -> {
			exchange.sendResponseHeaders(200, 10);
			OutputStream body = exchange.getResponseBody();
			body.write("ab".getBytes(StandardCharsets.US_ASCII));
			body.flush();
			Thread.sleep(pause);
		});
	}

	URI url() {
		return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/hooks/approval");
	}

	/** The calls so far, in the order they came in. */
	List<Call> calls() {
		return calls;
	}

	@Override
	public void close() {
		server.stop(0);
		handlers.shutdownNow();
	}
}

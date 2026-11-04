package io.github.dmlpyunus.approvalsystem.notification;

import static io.github.dmlpyunus.approvalsystem.integration.DemoSystems.ANNOUNCEMENTS_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/** The live stream over real HTTP, read the way the web app reads it, logged in as the demo users. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class LiveUpdatesTests {

	// 1,000 x 60.00 = 60,000 TL: level 3, two approvals from approvers at level 3 or above
	static final String LEVEL_3_ORDER = "{\"symbol\":\"TUPRS\",\"side\":\"SELL\",\"quantity\":1000,\"price\":60.00}";

	@LocalServerPort int port;

	final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
	final Map<String, String> tokens = new ConcurrentHashMap<>();

	@Test
	void approversAndAdminsFollowTheRequestAndTheTraderHearsOfTheOrder() throws Exception {
		try (Live approver3 = open("approver3"); Live approver2 = open("approver2"); Live admin = open("admin");
				Live trader = open("trader")) {
			String orderId = read(call("trader", "POST", "/api/orders", LEVEL_3_ORDER), "$.id");
			String requestId = read(call("admin", "GET", "/api/orders/" + orderId, null), "$.approvalRequestId");
			// placed: the trader's other screens show it too
			trader.next("order", orderId);

			approver3.next("request", requestId, "SUBMITTED");
			admin.next("request", requestId, "SUBMITTED");

			call("approver3", "POST", "/api/approvals/" + requestId + "/approve", null);
			admin.next("request", requestId, "DECIDED");
			call("approver5", "POST", "/api/approvals/" + requestId + "/approve", null);
			admin.next("request", requestId, "CLOSED");
			approver3.next("request", requestId, "CLOSED");

			// settled
			trader.next("order", orderId);
			// level 3 is above approver2, and requests are not the trader's business
			assertThat(approver2.received()).noneMatch(message -> message.contains(requestId));
			assertThat(trader.received()).noneMatch(message -> message.startsWith("request"));
		}
	}

	@Test
	void theRequesterHearsWhenTheirRequestOpensAndCloses() throws Exception {
		try (Live requester = open("requester"); Live admin = open("admin")) {
			String requestId = announce("live-" + UUID.randomUUID());

			// opened, and nothing more than that: the app loads the list through the API
			assertThat(requester.next("mine")).isEqualTo("mine {}");

			// a decision that leaves the request open is no news to the requester
			call("approver3", "POST", "/api/approvals/" + requestId + "/approve", null);
			admin.next("request", requestId, "DECIDED");
			assertMines(requester, 1);

			call("approver4", "POST", "/api/approvals/" + requestId + "/approve", null);
			admin.next("request", requestId, "CLOSED");

			// closed
			assertThat(requester.next("mine")).isEqualTo("mine {}");
			assertMines(requester, 2);
			// requests are the business of those who decide
			assertThat(requester.received()).noneMatch(message -> message.startsWith("request"));
		}
	}

	@Test
	void theRequesterHearsWhenTheirRequestIsRejectedOrCancelled() throws Exception {
		try (Live requester = open("requester")) {
			// an admin rejects it alone
			String rejected = announce("live-" + UUID.randomUUID());
			assertThat(requester.next("mine")).isEqualTo("mine {}");
			call("admin", "POST", "/api/approvals/" + rejected + "/admin-reject", "{\"reason\":\"Bakım ertelendi\"}");
			assertThat(requester.next("mine")).isEqualTo("mine {}");
			assertMines(requester, 2);

			// the system it came from cancels it
			String id = "live-" + UUID.randomUUID();
			announce(id);
			assertThat(requester.next("mine")).isEqualTo("mine {}");
			send(ANNOUNCEMENTS_KEY, "POST", "/api/requests/" + id + "/cancel", null);
			assertThat(requester.next("mine")).isEqualTo("mine {}");
			assertMines(requester, 4);
		}
	}

	@Test
	void theStreamNeedsALogin() throws Exception {
		HttpResponse<Void> response = http.send(HttpRequest.newBuilder(uri("/api/live")).build(), BodyHandlers.discarding());

		assertThat(response.statusCode()).isEqualTo(401);
	}

	private Live open(String username) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(uri("/api/live"))
			.header("Authorization", "Bearer " + token(username))
			.header("Accept", "text/event-stream")
			.build();
		HttpResponse<Stream<String>> response = http.send(request, BodyHandlers.ofLines());
		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("text/event-stream"));
		return new Live(response.body());
	}

	private String call(String username, String method, String path, String json) throws Exception {
		return send(token(username), method, path, json);
	}

	/** A call with a bearer token: a user's, or the key of a connected system. */
	private String send(String bearer, String method, String path, String json) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(uri(path))
			.header("Authorization", "Bearer " + bearer)
			.method(method, json == null ? BodyPublishers.noBody() : BodyPublishers.ofString(json));
		if (json != null) {
			request.header("Content-Type", "application/json");
		}
		HttpResponse<String> response = http.send(request.build(), BodyHandlers.ofString());
		assertThat(response.statusCode()).as("%s %s", method, path).isBetween(200, 299);
		return response.body();
	}

	/** Puts a request for the demo requester behind the gate as the announcement system, at level 3. Returns its id. */
	private String announce(String id) throws Exception {
		String request = "{\"id\":\"" + id
				+ "\",\"level\":3,\"requestedBy\":\"requester\",\"title\":\"Bakım duyurusu\"}";
		return read(send(ANNOUNCEMENTS_KEY, "POST", "/api/requests", request), "$.requestId");
	}

	private String token(String username) {
		return tokens.computeIfAbsent(username, name -> {
			try {
				HttpRequest login = HttpRequest.newBuilder(uri("/api/auth/login"))
					.header("Content-Type", "application/json")
					.POST(BodyPublishers.ofString("{\"username\":\"" + name + "\",\"password\":\"demo\"}"))
					.build();
				return read(http.send(login, BodyHandlers.ofString()).body(), "$.accessToken");
			}
			catch (Exception e) {
				throw new IllegalStateException(e);
			}
		});
	}

	private URI uri(String path) {
		return URI.create("http://localhost:" + port + path);
	}

	private static String read(String json, String path) {
		return JsonPath.read(json, path).toString();
	}

	/**
	 * Exactly {@code count} {@code mine} messages have come, and no more come in the next half second. A message
	 * is sent after the one the test waited for, and takes a moment more to arrive.
	 */
	private static void assertMines(Live live, int count) {
		await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(5))
			.untilAsserted(() -> assertThat(live.received().stream().filter(message -> message.startsWith("mine")))
				.hasSize(count));
	}

	/** One open stream. Each event is kept as its name and data, such as {@code request {"requestId":...}}. */
	static final class Live implements AutoCloseable {

		private final Stream<String> lines;
		private final BlockingQueue<String> unread = new LinkedBlockingQueue<>();
		private final List<String> received = new CopyOnWriteArrayList<>();

		Live(Stream<String> lines) {
			this.lines = lines;
			Thread.ofVirtual().start(this::read);
		}

		/** Waits for the next event called {@code name} whose data contains all of {@code text}, skipping others. */
		String next(String name, String... text) throws InterruptedException {
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
			while (true) {
				String message = unread.poll(Math.max(deadline - System.nanoTime(), 0), TimeUnit.NANOSECONDS);
				assertThat(message).as("a %s event with %s", name, List.of(text)).isNotNull();
				if (message.startsWith(name + " ") && Arrays.stream(text).allMatch(message::contains)) {
					return message;
				}
			}
		}

		List<String> received() {
			return received;
		}

		private void read() {
			StringBuilder event = new StringBuilder();
			try {
				lines.forEach(line -> {
					if (line.startsWith("event:")) {
						event.append(line.substring("event:".length()).strip());
					}
					else if (line.startsWith("data:")) {
						event.append(' ').append(line.substring("data:".length()).strip());
					}
					else if (line.isEmpty() && !event.isEmpty()) {
						received.add(event.toString());
						unread.add(event.toString());
						event.setLength(0);
					}
				});
			}
			catch (UncheckedIOException e) {
				// the stream was closed
			}
		}

		@Override
		public void close() {
			lines.close();
		}
	}
}

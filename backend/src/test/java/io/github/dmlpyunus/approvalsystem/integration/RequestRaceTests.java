package io.github.dmlpyunus.approvalsystem.integration;

import static io.github.dmlpyunus.approvalsystem.integration.DemoSystems.PRICE_CHANGES_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * A system retries while its first call is still running: over real HTTP, two calls with one id open one request, and
 * the one that comes second answers with it.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class RequestRaceTests {

	@LocalServerPort int port;
	@Autowired JdbcTemplate jdbc;
	@Autowired SystemRequests requests;
	@Autowired TransactionTemplate transactions;

	final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
	final String id = "race-" + UUID.randomUUID();

	@Test
	void twoRacingCallsOpenOneRequest() throws Exception {
		String body = body("Kulaklık indirimi %20");
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch go = new CountDownLatch(1);

		List<HttpResponse<String>> answers = new ArrayList<>();
		try (ExecutorService callers = Executors.newFixedThreadPool(2)) {
			Callable<HttpResponse<String>> call = () -> {
				ready.countDown();
				go.await();
				return post(body);
			};
			Future<HttpResponse<String>> first = callers.submit(call);
			Future<HttpResponse<String>> second = callers.submit(call);
			ready.await();
			go.countDown();
			answers.add(first.get(30, TimeUnit.SECONDS));
			answers.add(second.get(30, TimeUnit.SECONDS));
		}

		assertThat(answers).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(201, 200);
		assertThat(read(answers.get(0).body(), "$.requestId")).isEqualTo(read(answers.get(1).body(), "$.requestId"));
		assertOneRequestOpened();
	}

	/**
	 * The same race with the winner held back: its transaction stays open until both other calls wait behind it, so
	 * they have looked for the id, found nothing, and then lose it, every time.
	 */
	@Test
	void aCallThatLosesTheRaceAnswersWithTheWinner() throws Exception {
		SystemPrincipal system = new SystemPrincipal(DemoSystems.PRICE_CHANGES, "price-change");
		String retry = body("Kulaklık indirimi %20");
		String other = body("Kulaklık indirimi %25");

		List<Future<HttpResponse<String>>> losers = new ArrayList<>();
		String won;
		try (ExecutorService callers = Executors.newFixedThreadPool(2)) {
			won = transactions.execute(winning -> {
				// Opens the request as a call would, and keeps the audit trail and the id until the commit
				String requestId = requests.submit(system, JsonMapper.shared().readValue(retry, NewRequest.class))
					.view().requestId().toString();
				losers.add(callers.submit(() -> post(retry)));
				losers.add(callers.submit(() -> post(other)));
				// Both are waiting for the audit trail, which the winner holds
				await().atMost(Duration.ofSeconds(15)).until(() -> jdbc.queryForObject(
						"SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted",
						Integer.class) >= 2);
				return requestId;
			});

			HttpResponse<String> repeat = losers.get(0).get(30, TimeUnit.SECONDS);
			HttpResponse<String> conflict = losers.get(1).get(30, TimeUnit.SECONDS);
			// The one that only retried finds the winner's request; the one with other content is a conflict
			assertThat(repeat.statusCode()).isEqualTo(200);
			assertThat(read(repeat.body(), "$.requestId")).isEqualTo(won);
			assertThat(conflict.statusCode()).isEqualTo(409);
		}

		// What the losers began went away with their transactions: the request and its audit entry are the winner's
		assertOneRequestOpened();
		assertThat(jdbc.queryForObject(
				"SELECT count(*) FROM audit_entry WHERE subject_type = 'price-change' AND subject_id = ?",
				Integer.class, id)).isEqualTo(1);
		assertThat(read(call("GET", "/api/audit/check", "admin"), "$.intact")).isEqualTo("true");
	}

	/** The admin sees one pending request under the id, and the database holds one. */
	private void assertOneRequestOpened() throws Exception {
		List<?> pending = JsonPath.read(call("GET", "/api/approvals?status=PENDING_APPROVAL", "admin"),
				"$[?(@.subject.id == '" + id + "')].id");
		assertThat(pending).hasSize(1);
		assertThat(jdbc.queryForObject(
				"SELECT count(*) FROM approval_request WHERE subject_type = 'price-change' AND subject_id = ?",
				Integer.class, id)).isEqualTo(1);
	}

	/** A price change sent as a system sends it, under the id of this test. */
	private String body(String title) {
		Map<String, String> details = new LinkedHashMap<>();
		details.put("Ürün", "Kulaklık");
		details.put("İndirim", "%20");
		return JsonMapper.shared().writeValueAsString(new NewRequest(id, 3, "requester", title, details));
	}

	private HttpResponse<String> post(String body) throws Exception {
		HttpRequest request = HttpRequest.newBuilder(uri("/api/requests"))
			.header("Authorization", "Bearer " + PRICE_CHANGES_KEY)
			.header("Content-Type", "application/json")
			.timeout(Duration.ofSeconds(30))
			.POST(BodyPublishers.ofString(body))
			.build();
		return http.send(request, BodyHandlers.ofString());
	}

	/** Calls the API as a demo user and returns the body of a successful answer. */
	private String call(String method, String path, String username) throws Exception {
		HttpResponse<String> login = http.send(HttpRequest.newBuilder(uri("/api/auth/login"))
			.header("Content-Type", "application/json")
			.POST(BodyPublishers.ofString("{\"username\":\"" + username + "\",\"password\":\"demo\"}"))
			.build(), BodyHandlers.ofString());
		HttpResponse<String> response = http.send(HttpRequest.newBuilder(uri(path))
			.header("Authorization", "Bearer " + read(login.body(), "$.accessToken"))
			.method(method, BodyPublishers.noBody())
			.build(), BodyHandlers.ofString());
		assertThat(response.statusCode()).as("%s %s", method, path).isEqualTo(200);
		return response.body();
	}

	private URI uri(String path) {
		return URI.create("http://localhost:" + port + path);
	}

	private static String read(String json, String path) {
		return JsonPath.read(json, path).toString();
	}
}

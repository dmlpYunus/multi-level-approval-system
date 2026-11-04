package io.github.dmlpyunus.approvalsystem.integration;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static io.github.dmlpyunus.approvalsystem.integration.DemoSystems.ANNOUNCEMENTS_KEY;
import static io.github.dmlpyunus.approvalsystem.integration.DemoSystems.PRICE_CHANGES_KEY;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.DemoLogin;
import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * The requests API from the outside, with the keys of the demo systems. The database is shared with the other tests,
 * so every test sends its requests under ids of its own.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RequestApiTests {

	static final String DETAILS = "{\"Ürün\":\"Kulaklık\",\"İndirim\":\"%20\"}";

	@Autowired MockMvcTester mvc;
	@Autowired JdbcTemplate jdbc;
	DemoLogin demo;
	final String id = fresh();

	@BeforeEach
	void setUp() {
		demo = new DemoLogin(mvc);
	}

	@Test
	void aSystemPutsARequestBehindTheGate() {
		// level 3: two approvals from approvers at level 3 or above
		MvcTestResult sent = send(PRICE_CHANGES_KEY, body(id, 3, "requester", "Kulaklık indirimi %20", DETAILS));

		assertThat(sent).hasStatus(HttpStatus.CREATED).hasHeader("Location", "http://localhost/api/requests/" + id);
		assertThat(sent).bodyJson().extractingPath("$").asMap()
			.containsOnlyKeys("id", "requestId", "status", "decideBy");
		assertThat(sent).bodyJson().extractingPath("$.id").isEqualTo(id);
		assertThat(sent).bodyJson().extractingPath("$.status").isEqualTo("PENDING_APPROVAL");
		// approver3's queue has it with its subject, title and details, in the order sent
		String requestId = read(sent, "$.requestId");
		MvcTestResult queue = demo.as("approver3", mvc.get().uri("/api/approvals/pending"));
		String queued = "$[?(@.id == '" + requestId + "')]";
		assertThat(queue).bodyJson().extractingPath(queued + ".subject.type").asArray().containsExactly("price-change");
		assertThat(queue).bodyJson().extractingPath(queued + ".subject.id").asArray().containsExactly(id);
		assertThat(queue).bodyJson().extractingPath(queued + ".title").asArray()
			.containsExactly("Kulaklık indirimi %20");
		assertThat(queue).bodyJson().extractingPath(queued + ".details[*].label").asArray()
			.containsExactly("Ürün", "İndirim");
		assertThat(queue).bodyJson().extractingPath(queued + ".details[*].value").asArray()
			.containsExactly("Kulaklık", "%20");
	}

	@Test
	void aRepeatWithTheSameContentFindsTheSameRequest() {
		String body = body(id, 3, "requester", "Kulaklık indirimi %20", DETAILS);

		MvcTestResult first = send(PRICE_CHANGES_KEY, body);
		MvcTestResult again = send(PRICE_CHANGES_KEY, body);

		assertThat(first).hasStatus(HttpStatus.CREATED);
		assertThat(again).hasStatusOk().doesNotContainHeader(HttpHeaders.LOCATION);
		assertThat(read(again, "$.requestId")).isEqualTo(read(first, "$.requestId"));
		assertThat(read(again, "$.decideBy")).isEqualTo(read(first, "$.decideBy"));
		assertThat(requestsOpened(id)).isEqualTo(1);
	}

	@Test
	void theSameIdWithOtherContentIsAConflict() {
		MvcTestResult first = send(PRICE_CHANGES_KEY, body(id, 3, "requester", "Kulaklık indirimi %20", DETAILS));
		assertThat(first).hasStatus(HttpStatus.CREATED);

		// Every part of the content tells it from a retry, and so does the order of the details
		for (String other : List.of(
				body(id, 3, "requester", "Kulaklık indirimi %25", DETAILS),
				body(id, 4, "requester", "Kulaklık indirimi %20", DETAILS),
				body(id, 3, "requester2", "Kulaklık indirimi %20", DETAILS),
				body(id, 3, "requester", "Kulaklık indirimi %20",
						"{\"Ürün\":\"Kulaklık Pro\",\"İndirim\":\"%20\"}"),
				body(id, 3, "requester", "Kulaklık indirimi %20", "{\"İndirim\":\"%20\",\"Ürün\":\"Kulaklık\"}"),
				body(id, 3, "requester", "Kulaklık indirimi %20", "{\"Ürün\":\"Kulaklık\"}"),
				body(id, 3, "requester", "Kulaklık indirimi %20", null))) {
			assertThat(send(PRICE_CHANGES_KEY, other)).hasStatus(HttpStatus.CONFLICT)
				.hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		}

		// The request stands as it was sent, and nothing else was opened
		assertThat(get(PRICE_CHANGES_KEY, id)).hasStatusOk()
			.bodyJson().extractingPath("$.requestId").isEqualTo(read(first, "$.requestId"));
		assertThat(requestsOpened(id)).isEqualTo(1);
	}

	@Test
	void anUnknownRequesterIsUnprocessable() {
		assertThat(send(PRICE_CHANGES_KEY, body(id, 1, "nobody", "Kulaklık indirimi %20", null)))
			.hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
			.hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);

		// Nothing was kept: the id is still free
		assertThat(requestsOpened(id)).isZero();
		assertThat(send(PRICE_CHANGES_KEY, body(id, 1, "requester", "Kulaklık indirimi %20", null)))
			.hasStatus(HttpStatus.CREATED);
	}

	@Test
	void anUndefinedLevelIsUnprocessable() {
		MvcTestResult refused = send(PRICE_CHANGES_KEY, body(id, 9, "requester", "Kulaklık indirimi %20", null));

		assertThat(refused).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
			.hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
		// The answer does not repeat the level: no level is in what a system reads
		assertThat(refused).bodyJson().extractingPath("$.detail").isEqualTo("The level has no policy.");
		assertThat(refused).bodyText().doesNotContain("9");
		assertThat(send(PRICE_CHANGES_KEY, body(id, -1, "requester", "Kulaklık indirimi %20", null)))
			.hasStatus(HttpStatus.BAD_REQUEST);

		assertThat(requestsOpened(id)).isZero();
	}

	@Test
	void levelZeroIsApprovedAtOnce() {
		MvcTestResult sent = send(PRICE_CHANGES_KEY, body(id, 0, "requester", "Kulaklık indirimi %20", null));

		assertThat(sent).hasStatus(HttpStatus.CREATED);
		assertThat(sent).bodyJson().extractingPath("$").asMap().containsOnlyKeys("id", "requestId", "status");
		assertThat(sent).bodyJson().extractingPath("$.status").isEqualTo("APPROVED");
		// It stays so for whoever asks later, and there is nothing left to cancel
		assertThat(get(PRICE_CHANGES_KEY, id)).hasStatusOk().bodyJson().extractingPath("$.status")
			.isEqualTo("APPROVED");
		assertThat(cancel(PRICE_CHANGES_KEY, id)).hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void limitsAreChecked() {
		String title = "Kulaklık indirimi %20";
		// The title: 120 characters, not 121
		assertThat(send(PRICE_CHANGES_KEY, body(fresh(), 1, "requester", "t".repeat(120), null)))
			.hasStatus(HttpStatus.CREATED);
		assertThat(send(PRICE_CHANGES_KEY, body(fresh(), 1, "requester", "t".repeat(121), null)))
			.hasStatus(HttpStatus.BAD_REQUEST);
		// The details: 12 lines, not 13
		assertThat(send(PRICE_CHANGES_KEY, body(fresh(), 1, "requester", title, details(12))))
			.hasStatus(HttpStatus.CREATED);
		assertThat(send(PRICE_CHANGES_KEY, body(fresh(), 1, "requester", title, details(13))))
			.hasStatus(HttpStatus.BAD_REQUEST);
		// A label of 40 characters and a value of 200, not 41 and 201
		assertThat(send(PRICE_CHANGES_KEY, body(fresh(), 1, "requester", title,
				"{\"" + "l".repeat(40) + "\":\"" + "v".repeat(200) + "\"}"))).hasStatus(HttpStatus.CREATED);
		assertThat(send(PRICE_CHANGES_KEY, body(fresh(), 1, "requester", title,
				"{\"" + "l".repeat(41) + "\":\"v\"}"))).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(send(PRICE_CHANGES_KEY, body(fresh(), 1, "requester", title,
				"{\"l\":\"" + "v".repeat(201) + "\"}"))).hasStatus(HttpStatus.BAD_REQUEST);
		// Both are text, and neither is blank
		for (String details : List.of("{\" \":\"v\"}", "{\"l\":\"\"}", "{\"l\":\" \"}", "{\"l\":null}")) {
			assertThat(send(PRICE_CHANGES_KEY, body(fresh(), 1, "requester", title, details)))
				.hasStatus(HttpStatus.BAD_REQUEST);
		}
		// A value is text: an object or an array is not
		for (String details : List.of("{\"l\":{\"a\":1}}", "{\"l\":[\"a\"]}", "[\"a\"]", "\"a\"")) {
			assertThat(send(PRICE_CHANGES_KEY, body(fresh(), 1, "requester", title, details)))
				.hasStatus(HttpStatus.BAD_REQUEST);
		}
		// JSON allows the NUL character and PostgreSQL's TEXT does not: it is refused up front, in the title, the
		// requester, a label and a value, and is not mistaken for the other call of a race
		for (String nul : List.of(
				body(fresh(), 1, "requester", "Kulaklık\0", null),
				body(fresh(), 1, "requester\0", title, null),
				body(fresh(), 1, "requester", title, "{\"l\\u0000\":\"v\"}"),
				body(fresh(), 1, "requester", title, "{\"l\":\"v\\u0000\"}"))) {
			assertThat(send(PRICE_CHANGES_KEY, nul)).hasStatus(HttpStatus.BAD_REQUEST);
		}
		// The id: letters, digits and . _ : - up to 100 characters, the first a letter or a digit, so that it is never
		// a dot segment ("." or "..") in the URL it is read and cancelled at
		String longest = (fresh() + "-".repeat(100)).substring(0, 100);
		assertThat(send(PRICE_CHANGES_KEY, body(longest, 1, "requester", title, null))).hasStatus(HttpStatus.CREATED);
		for (String badId : List.of(longest + "x", "has space", "ürün-1", "a/b", "", ".", "..", "-x")) {
			assertThat(send(PRICE_CHANGES_KEY, body(badId, 1, "requester", title, null)))
				.hasStatus(HttpStatus.BAD_REQUEST);
		}
		// What every request needs
		String valid = body(fresh(), 1, "requester", title, null);
		assertThat(send(PRICE_CHANGES_KEY, valid)).hasStatus(HttpStatus.CREATED);
		for (String missing : List.of(
				body(fresh(), 1, "requester", null, null),
				body(fresh(), 1, "requester", " ", null),
				body(fresh(), null, "requester", title, null),
				body(fresh(), 1, null, title, null),
				body(fresh(), 1, " ", title, null),
				body(null, 1, "requester", title, null),
				"{}",
				"{\"id\":",
				"[]")) {
			assertThat(send(PRICE_CHANGES_KEY, missing)).hasStatus(HttpStatus.BAD_REQUEST);
		}
	}

	@Test
	void anIdMayHavePunctuationAndItsLocationFindsTheRequest() {
		String punctuated = "t-" + UUID.randomUUID() + ".v1_a:b-c";

		MvcTestResult sent = send(PRICE_CHANGES_KEY, body(punctuated, 1, "requester", "Kulaklık indirimi %20", null));
		assertThat(sent).hasStatus(HttpStatus.CREATED);

		// Followed as it was given, the Location finds the request under the id that was sent
		URI location = URI.create(sent.getResponse().getHeader(HttpHeaders.LOCATION));
		assertThat(mvc.get().uri(location).header(HttpHeaders.AUTHORIZATION, "Bearer " + PRICE_CHANGES_KEY))
			.hasStatusOk().bodyJson().extractingPath("$.id").isEqualTo(punctuated);
	}

	@Test
	void textArrivesAsItWasSent() {
		String title = "Kulaklık \"Pro\" \\ indirimi";
		MvcTestResult sent = send(PRICE_CHANGES_KEY,
				body(id, 3, "requester", title, "{\"Not\":\"satır 1\\nsatır 2\"}"));
		assertThat(sent).hasStatus(HttpStatus.CREATED);

		MvcTestResult seen = demo.as("approver3", mvc.get().uri("/api/approvals/{id}", read(sent, "$.requestId")));
		assertThat(seen).hasStatusOk();
		assertThat(seen).bodyJson().extractingPath("$.title").isEqualTo(title);
		assertThat(seen).bodyJson().extractingPath("$.details[0].label").isEqualTo("Not");
		assertThat(seen).bodyJson().extractingPath("$.details[0].value").isEqualTo("satır 1\nsatır 2");
		// The audit trail hashed the same text, so it still verifies
		assertThat(demo.as("admin", mvc.get().uri("/api/audit/check")))
			.hasStatusOk().bodyJson().extractingPath("$.intact").isEqualTo(true);
	}

	@Test
	void theFingerprintIsPinned() {
		assertThat(send(PRICE_CHANGES_KEY, body(id, 3, "requester", "Kulaklık \"Pro\" \\ indirimi",
				"{\"Ürün\":\"Kulaklık\",\"Not\":\"satır 1\\nsatır 2\"}"))).hasStatus(HttpStatus.CREATED);

		// The SHA-256 of the content as this JSON text, with escapes for the quotes, the backslash and the line break.
		// A system retries against the fingerprints stored before, so it must never change:
		// [3,"requester","Kulaklık \"Pro\" \\ indirimi",[["Ürün","Kulaklık"],["Not","satır 1\nsatır 2"]]]
		assertThat(jdbc.queryForObject("SELECT fingerprint FROM system_request WHERE external_id = ?", String.class,
				id)).isEqualTo("6c79e2d2ce3fc921350d3e67d0208404c7187d6f260c5fd454e6ef1848fb9e92");
	}

	@Test
	void aSystemFollowsOnlyItsOwnRequests() {
		MvcTestResult sent = send(PRICE_CHANGES_KEY, body(id, 3, "requester", "Kulaklık indirimi %20", DETAILS));
		assertThat(sent).hasStatus(HttpStatus.CREATED);

		MvcTestResult own = get(PRICE_CHANGES_KEY, id);
		assertThat(own).hasStatusOk();
		assertThat(own).bodyJson().extractingPath("$").asMap()
			.containsOnlyKeys("id", "requestId", "status", "decideBy");
		assertThat(own).bodyJson().extractingPath("$.requestId").isEqualTo(read(sent, "$.requestId"));
		assertThat(own).bodyJson().extractingPath("$.status").isEqualTo("PENDING_APPROVAL");
		// Another system does not find it, nor cancel it
		assertThat(get(ANNOUNCEMENTS_KEY, id)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(cancel(ANNOUNCEMENTS_KEY, id)).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(get(PRICE_CHANGES_KEY, id)).hasStatusOk().bodyJson().extractingPath("$.status")
			.isEqualTo("PENDING_APPROVAL");
		// and nobody finds what was never sent
		assertThat(get(PRICE_CHANGES_KEY, fresh())).hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void theSameIdOfAnotherSystemIsAnotherRequest() {
		MvcTestResult prices = send(PRICE_CHANGES_KEY, body(id, 3, "requester", "Kulaklık indirimi %20", null));
		MvcTestResult announcements = send(ANNOUNCEMENTS_KEY, body(id, 3, "requester", "Bakım duyurusu", null));

		assertThat(prices).hasStatus(HttpStatus.CREATED);
		assertThat(announcements).hasStatus(HttpStatus.CREATED);
		assertThat(read(announcements, "$.requestId")).isNotEqualTo(read(prices, "$.requestId"));
		// Each is filed under its system's code
		assertThat(jdbc.queryForObject("SELECT subject_type FROM approval_request WHERE id = ?", String.class,
				UUID.fromString(read(announcements, "$.requestId")))).isEqualTo("announcement");
	}

	@Test
	void aSystemCancelsAPendingRequest() {
		assertThat(send(PRICE_CHANGES_KEY, body(id, 3, "requester", "Kulaklık indirimi %20", DETAILS)))
			.hasStatus(HttpStatus.CREATED);

		assertThat(cancel(PRICE_CHANGES_KEY, id)).hasStatus(HttpStatus.NO_CONTENT);

		MvcTestResult after = get(PRICE_CHANGES_KEY, id);
		assertThat(after).hasStatusOk();
		assertThat(after).bodyJson().extractingPath("$.status").isEqualTo("CANCELLED");
		assertThat(after).bodyJson().extractingPath("$").asMap().containsOnlyKeys("id", "requestId", "status");
		// Once is enough
		assertThat(cancel(PRICE_CHANGES_KEY, id)).hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void aStaffRequesterIsNoApproverOfTheirOwnRequest() {
		// level 1: one approval from an approver at level 1 or above
		MvcTestResult sent = send(PRICE_CHANGES_KEY, body(id, 1, "approver4", "Kulaklık indirimi %20", null));
		assertThat(sent).hasStatus(HttpStatus.CREATED);
		String requestId = read(sent, "$.requestId");

		assertThat(demo.as("approver4", mvc.get().uri("/api/approvals/pending")))
			.hasStatusOk().bodyJson().extractingPath("$[*].id").asArray().doesNotContain(requestId);
		assertThat(demo.as("approver5", mvc.get().uri("/api/approvals/pending")))
			.hasStatusOk().bodyJson().extractingPath("$[*].id").asArray().contains(requestId);
	}

	/** Until the README tells it, the API docs are what a system's developer reads. */
	@Test
	void theApiDocsTellWhatItAnswersAndWhatItTakes() {
		MvcTestResult docs = mvc.get().uri("/v3/api-docs").exchange();
		assertThat(docs).hasStatusOk();

		// What each call is answered with, by status: the success of each, and the ways it fails
		assertThat(docs).bodyJson().extractingPath("$.paths['/api/requests'].post.responses").asMap()
			.containsOnlyKeys("200", "201", "400", "401", "409", "422", "503");
		assertThat(docs).bodyJson().extractingPath("$.paths['/api/requests'].post.responses['201'].headers").asMap()
			.containsOnlyKeys("Location");
		assertThat(docs).bodyJson().extractingPath("$.paths['/api/requests/{id}'].get.responses").asMap()
			.containsOnlyKeys("200", "401", "404", "503");
		assertThat(docs).bodyJson().extractingPath("$.paths['/api/requests/{id}/cancel'].post.responses").asMap()
			.containsOnlyKeys("204", "401", "404", "409", "503");
		// A failure is not a request: its body is a problem
		assertThat(docs).bodyJson().extractingPath("$.paths['/api/requests'].post.responses['409'].content").asMap()
			.containsOnlyKeys("application/problem+json");
		assertThat(docs).bodyJson().extractingPath("$.paths['/api/requests'].post.responses['201'].content").asMap()
			.containsOnlyKeys("application/json");

		// What a request may hold: the limits of the checks, as limits and in words for those that have no place
		String request = "$.components.schemas.NewRequest.properties";
		assertThat(docs).bodyJson().extractingPath(request + ".title.minLength").isEqualTo(1);
		assertThat(docs).bodyJson().extractingPath(request + ".title.maxLength").isEqualTo(120);
		assertThat(docs).bodyJson().extractingPath(request + ".id.pattern").isEqualTo("[A-Za-z0-9][A-Za-z0-9._:-]{0,99}");
		assertThat(docs).bodyJson().extractingPath(request + ".details.maxProperties").isEqualTo(12);
		assertThat(docs).bodyJson().extractingPath(request + ".details.description").asString()
			.contains("At most 12 lines", "label has 1 to 40 characters", "value 1 to 200");
	}

	private MvcTestResult send(String key, String body) {
		return mvc.post().uri("/api/requests")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)
			.exchange();
	}

	private MvcTestResult get(String key, String id) {
		return mvc.get().uri("/api/requests/{id}", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + key).exchange();
	}

	private MvcTestResult cancel(String key, String id) {
		return mvc.post().uri("/api/requests/{id}/cancel", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.exchange();
	}

	/** How many requests the gate holds for a price change sent under {@code id}. */
	private int requestsOpened(String id) {
		return jdbc.queryForObject(
				"SELECT count(*) FROM approval_request WHERE subject_type = 'price-change' AND subject_id = ?",
				Integer.class, id);
	}

	/**
	 * A request as a system sends it. The text is escaped here and {@code details} is JSON as it is sent; a null
	 * level, title or details is left out of the body, and a null id or requester is sent as a JSON null.
	 */
	private static String body(String id, Integer level, String requestedBy, String title, String details) {
		List<String> fields = new ArrayList<>();
		fields.add("\"id\":" + text(id));
		if (level != null) {
			fields.add("\"level\":" + level);
		}
		fields.add("\"requestedBy\":" + text(requestedBy));
		if (title != null) {
			fields.add("\"title\":" + text(title));
		}
		if (details != null) {
			fields.add("\"details\":" + details);
		}
		return "{" + String.join(",", fields) + "}";
	}

	private static String text(String value) {
		return JsonMapper.shared().writeValueAsString(value);
	}

	/** {@code count} lines, as JSON. */
	private static String details(int count) {
		return IntStream.rangeClosed(1, count)
			.mapToObj(i -> "\"Satır " + i + "\":\"Değer " + i + "\"")
			.collect(Collectors.joining(",", "{", "}"));
	}

	private static String fresh() {
		return "t-" + UUID.randomUUID();
	}
}

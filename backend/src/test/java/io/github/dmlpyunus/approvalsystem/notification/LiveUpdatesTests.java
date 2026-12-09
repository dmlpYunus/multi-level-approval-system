package io.github.dmlpyunus.approvalsystem.notification;

import static io.github.dmlpyunus.approvalsystem.integration.DemoSystems.ANNOUNCEMENTS_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import io.github.dmlpyunus.approvalsystem.DemoCodes;
import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRequested;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalPolicy;
import io.github.dmlpyunus.approvalsystem.approval.Quorum;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.audit.AccountEvent;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange;
import io.github.dmlpyunus.approvalsystem.audit.AuditAction;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import io.github.dmlpyunus.approvalsystem.identity.TokensEnded;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The live stream over real HTTP, read the way the web app reads it, logged in as the demo users. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class LiveUpdatesTests {

	// 1,000 x 60.00 = 60,000 TL: level 3, two approvals from approvers at level 3 or above
	static final String LEVEL_3_ORDER = "{\"symbol\":\"TUPRS\",\"side\":\"SELL\",\"quantity\":1000,\"price\":60.00}";

	@LocalServerPort int port;

	@Autowired LiveMessages liveMessages;
	@Autowired ApplicationEventPublisher events;
	@Autowired TransactionTemplate transactions;
	@Autowired WebApplicationContext context;
	@Autowired JwtDecoder jwtDecoder;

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
	void aClosedPersonsOpenStreamEndsAndOthersStayOpen() throws Exception {
		Added person = addUser();
		// reopened, and closed for good: the database is shared
		try (Cleanup _ = afterwards(() -> {
				call("admin", "POST", "/api/admin/users/" + person.id() + "/reopen", null);
				closeAdmin(person);
			});
			Live closed = open(person.username()); Live trader = open("trader")) {
			call("admin", "POST", "/api/admin/users/" + person.id() + "/close", null);

			closed.completes();
			// the stream of someone else is still open, and still hears
			String orderId = read(call("trader", "POST", "/api/orders", LEVEL_3_ORDER), "$.id");
			// the order must not stay pending in the shared database
			try (Cleanup _ = afterwards(() -> call("trader", "POST", "/api/orders/" + orderId + "/cancel", null))) {
				trader.next("order", orderId);
				assertThat(trader.completed()).isFalse();
			}
		}
	}

	@Test
	void whateverEndsAPersonsTokensEndsTheirStreamAndNothingElseDoes() throws Exception {
		// the resets and a person's own password change are refused over HTTP while the demo data is on, so the event
		// they publish is published here as the identity module publishes it, in a transaction; RealModeTests has each of
		// the four publish it
		Added person = addUser();
		try (Cleanup _ = afterwards(() -> closeAdmin(person));
			Live ended = open(person.username()); Live trader = open("trader")) {
			transactions.executeWithoutResult(status -> events.publishEvent(new TokensEnded(UUID.fromString(person.id()))));

			ended.completes();
			assertThat(trader.stays()).isTrue();
		}
		// a trail's entry ends nothing by itself, whatever its action: the identity module says what ends tokens. One
		// entry only, by the demo admin, as the trail is the shared database's
		Added other = addUser();
		try (Cleanup _ = afterwards(() -> closeAdmin(other));
			Live open = open(other.username())) {
			transactions.executeWithoutResult(status -> events.publishEvent(change(AuditAction.PASSWORD_RESET, other)));
			assertThat(open.stays()).isTrue();
		}
	}

	@Test
	void tokensEndedEndsEveryStreamOfThePerson() throws Exception {
		// TokensEnded ends every stream of the person, not one of them. It is published here as the identity module
		// publishes it, in a transaction, since the demo data refuses the password change that publishes it over HTTP.
		Added person = addUser();
		try (Cleanup _ = afterwards(() -> closeAdmin(person));
			Live first = open(person.username()); Live second = open(person.username())) {
			transactions.executeWithoutResult(status -> events.publishEvent(new TokensEnded(UUID.fromString(person.id()))));

			first.completes();
			second.completes();
		}
	}

	@Test
	void aStreamOpenedWithATokenThatNoLongerCountsEndsAtOnce() throws Exception {
		// the token passed the filter, and the person was closed before the stream was registered: the filter is
		// stood in for by a ready login, so that the token reaches the code that opens the stream
		Added person = addUser();
		try (Cleanup _ = afterwards(() -> {
			call("admin", "POST", "/api/admin/users/" + person.id() + "/reopen", null);
			closeAdmin(person);
		})) {
			Jwt token = jwtDecoder.decode(token(person.username()));
			call("admin", "POST", "/api/admin/users/" + person.id() + "/close", null);
			MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

			MvcResult result = mvc.perform(get("/api/live").accept(MediaType.TEXT_EVENT_STREAM)
					.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_TRADER")).jwt(login -> login.subject(token.getSubject())
						.claim("stamp", token.getClaimAsString("stamp"))
						.issuedAt(token.getIssuedAt()).expiresAt(token.getExpiresAt()))))
				.andReturn();

			assertThat(result.getResponse().getStatus()).isEqualTo(200);
			// MockMvc answers at once when the stream is completed, and waits out the two seconds when it is still open
			assertThatCode(() -> result.getAsyncResult(2000)).as("the stream is still open").doesNotThrowAnyException();
			assertThat(result.getResponse().getContentAsString()).as("nothing reached it").isEmpty();
		}
	}

	@Test
	void aRolledBackChangeLeavesTheStreamOpen() throws Exception {
		Added person = addUser();
		try (Cleanup _ = afterwards(() -> closeAdmin(person));
			Live stream = open(person.username())) {
			transactions.executeWithoutResult(status -> {
				events.publishEvent(new TokensEnded(UUID.fromString(person.id())));
				status.setRollbackOnly();
			});

			assertThat(stream.stays()).isTrue();
		}
	}

	@Test
	void aChangeToAUserTellsEveryAdminToReadTheUsersAgain() throws Exception {
		try (Live admin = open("admin"); Live approver = open("approver3")) {
			transactions.executeWithoutResult(status -> events.publishEvent(targeted(AuditAction.USER_CHANGED, "user")));

			assertThat(admin.next("users")).isEqualTo("users {}");
			assertNone(approver, "users");
			assertNone(admin, "systems");
			assertNone(admin, "policies");
		}
	}

	@Test
	void anAccountEventTellsEveryAdminToReadTheUsersAgain() throws Exception {
		try (Live admin = open("admin"); Live trader = open("trader")) {
			transactions.executeWithoutResult(status -> events.publishEvent(new AccountEvent(null,
					AuditAction.ADMIN_RECOVERED, new AdminChange.Target("user", UUID.randomUUID().toString(), "Live"),
					Instant.now())));

			assertThat(admin.next("users")).isEqualTo("users {}");
			assertNone(trader, "users");
		}
	}

	@Test
	void aChangeToASystemTellsAdminsToReadSystemsAndEveryScreenToReadTheTypeNames() throws Exception {
		try (Live admin = open("admin"); Live approver = open("approver3"); Live requester = open("requester")) {
			transactions.executeWithoutResult(status -> events.publishEvent(targeted(AuditAction.SYSTEM_CHANGED, "system")));

			assertThat(admin.next("systems")).isEqualTo("systems {}");
			assertThat(admin.next("types")).isEqualTo("types {}");
			assertThat(approver.next("types")).isEqualTo("types {}");
			assertThat(requester.next("types")).isEqualTo("types {}");
			assertNone(approver, "systems");
			assertNone(requester, "systems");
			assertNone(admin, "users");
		}
	}

	@Test
	void aRuleChangeTellsAdminsToReadThePoliciesAgain() throws Exception {
		try (Live admin = open("admin"); Live approver = open("approver3")) {
			transactions.executeWithoutResult(status -> events.publishEvent(targeted(AuditAction.RULE_CHANGED, "level")));

			assertThat(admin.next("policies")).isEqualTo("policies {}");
			assertNone(approver, "policies");
			assertNone(admin, "types");
		}
	}

	@Test
	void anAccountEventOfNoUserTellsNoOne() throws Exception {
		try (Live admin = open("admin")) {
			transactions.executeWithoutResult(status -> events.publishEvent(new AccountEvent(null,
					AuditAction.CODE_LOCKED, new AdminChange.Target("system", UUID.randomUUID().toString(), "Live"),
					Instant.now())));

			assertNone(admin, "users");
		}
	}

	@Test
	void aChangeThatRollsBackSendsNothing() throws Exception {
		try (Live admin = open("admin"); Live approver = open("approver3")) {
			transactions.executeWithoutResult(status -> {
				events.publishEvent(targeted(AuditAction.USER_CHANGED, "user"));
				events.publishEvent(targeted(AuditAction.SYSTEM_CHANGED, "system"));
				events.publishEvent(targeted(AuditAction.RULE_CHANGED, "level"));
				events.publishEvent(new AccountEvent(null, AuditAction.CODE_LOCKED,
						new AdminChange.Target("user", UUID.randomUUID().toString(), "Live"), Instant.now()));
				status.setRollbackOnly();
			});

			for (String name : List.of("users", "systems", "policies", "types")) {
				assertNone(admin, name);
				assertNone(approver, name);
			}
		}
	}

	private static AdminChange targeted(AuditAction action, String type) {
		return new AdminChange(DemoUsers.ADMIN, action, new AdminChange.Target(type, UUID.randomUUID().toString(), "Live"),
				List.of(), Instant.now());
	}

	private static AdminChange change(AuditAction action, Added person) {
		return new AdminChange(DemoUsers.ADMIN, action, new AdminChange.Target("user", person.id(), "Live"),
				List.of(), Instant.now());
	}

	/** Adds a user who logs in at once, as the demo data has it. */
	private Added addUser() throws Exception {
		String username = "live-" + UUID.randomUUID().toString().substring(0, 8);
		String added = send(token("admin"), "POST", "/api/admin/users",
				"{\"displayName\":\"Live\",\"username\":\"" + username + "\",\"email\":\"" + username
						+ "@example.com\",\"phoneNumber\":\"+905320000000\",\"role\":\"TRADER\"}");
		return new Added(read(added, "$.user.id"), username);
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
	void anApproverHearsOfANewMessage() throws Exception {
		try (Live approver4 = open("approver4"); Live approver3 = open("approver3"); Live approver2 = open("approver2");
				Live requester = open("requester"); Live trader = open("trader")) {
			// level 3: approver3 and above are eligible, approver2 is not
			String requestId = announce("live-" + UUID.randomUUID());

			// told that there is a message, and nothing of what it says: the app loads the boxes through the API
			assertThat(approver4.next("inbox")).isEqualTo("inbox {}");
			// and it is there to be read by then: the push waits for the planner's transaction to commit
			assertThat(inboxHolds("approver4", requestId)).isTrue();
			assertThat(approver3.next("inbox")).isEqualTo("inbox {}");
			assertThat(inboxHolds("approver3", requestId)).isTrue();

			// the boxes are the approvers' and the admins': nobody else hears, and no approver who is not asked
			assertNone(approver2, "inbox");
			assertNone(requester, "inbox");
			assertNone(trader, "inbox");
			// one message for each person however many channels it came by: level 3 has e-mail only here, and each
			// person heard once
			assertThat(approver4.received().stream().filter(message -> message.startsWith("inbox"))).hasSize(1);
		}
	}

	@Test
	void adminsHearOfABypassButNotTheOneWhoMadeIt() throws Exception {
		Added second = addAdmin();
		try (Cleanup _ = afterwards(() -> closeAdmin(second));
			Live admin = open("admin"); Live other = open(second.username()); Live approver3 = open("approver3")) {
			String requestId = announce("live-" + UUID.randomUUID());
			approver3.next("request", requestId, "SUBMITTED");
			other.next("request", requestId, "SUBMITTED");
			admin.next("request", requestId, "SUBMITTED");

			call("admin", "POST", "/api/approvals/" + requestId + "/bypass",
					"{\"reason\":\"Bakım penceresi\",\"code\":\"" + demoCode("admin") + "\"}");

			// the other admin hears of the bypass, by its name and the request, and that a message came for them
			assertThat(other.next("alert", requestId))
				.isEqualTo("alert {\"requestId\":\"" + requestId + "\",\"alert\":\"BYPASS\"}");
			assertHeard(other, "inbox {}");
			// the admin who made it hears the request close, and no alert of their own act
			admin.next("request", requestId, "CLOSED");
			assertNone(admin, "alert");
			assertNone(admin, "inbox");
			// an approver is no admin: the alert is not theirs
			approver3.next("request", requestId, "CLOSED");
			assertNone(approver3, "alert");
		}
	}

	@Test
	void adminsHearOfAReducedQuorum() throws Exception {
		try (Live admin = open("admin"); Live approver3 = open("approver3"); Live requester = open("requester")) {
			// no demo makes a quorum that asks for more approvals than there are approvers: the event is handed over
			RequestId id = RequestId.random();
			opened(requested(id, Set.of(DemoUsers.APPROVER_LEVEL_3), new Quorum(1, 1, false, true)));

			assertThat(admin.next("alert", id.value().toString()))
				.isEqualTo("alert {\"requestId\":\"" + id.value() + "\",\"alert\":\"QUORUM_REDUCED\"}");
			// the approver hears of the request as ever, and the alert is the admins'
			approver3.next("request", id.value().toString(), "SUBMITTED");
			assertNone(approver3, "alert");
			assertNone(requester, "alert");
		}
	}

	@Test
	void adminsHearOfARequestThatNobodyMayApprove() throws Exception {
		try (Live admin = open("admin"); Live approver3 = open("approver3")) {
			RequestId id = RequestId.random();
			opened(requested(id, Set.of(), new Quorum(0, 1, false, false)));

			assertThat(admin.next("alert", id.value().toString()))
				.isEqualTo("alert {\"requestId\":\"" + id.value() + "\",\"alert\":\"NO_APPROVER\"}");
			assertNone(approver3, "alert");
			// no more than that one, and not a reduced quorum too
			assertThat(admin.received().stream().filter(message -> message.startsWith("alert"))).hasSize(1);
		}
	}

	@Test
	void aRequestThatNeedsNoApprovalRaisesNoAlert() throws Exception {
		try (Live admin = open("admin"); Live requester = open("requester")) {
			opened(requested(RequestId.random(), Set.of(), new Quorum(0, 0, true, false)));

			// the requester hears of it, as of every request they send: the engine had its say before the check
			requester.next("mine");
			assertNone(admin, "alert");
		}
	}

	@Test
	void theStreamNeedsALogin() throws Exception {
		HttpResponse<Void> response = http.send(HttpRequest.newBuilder(uri("/api/live")).build(), BodyHandlers.discarding());

		assertThat(response.statusCode()).isEqualTo(401);
	}

	/** Whether the person's e-mail box holds a message that opens the request. */
	private boolean inboxHolds(String username, String requestId) throws Exception {
		List<?> found = JsonPath.read(call(username, "GET", "/api/inbox/email", null),
				"$[?(@.link == '/approvals/" + requestId + "')]");
		return !found.isEmpty();
	}

	/** Hears an event the engine published, on this thread, as the live messages' listener would after the commit. */
	private void opened(ApprovalRequested event) {
		LiveMessages direct = AopTestUtils.getTargetObject(liveMessages);
		direct.on(event);
	}

	/** A request opened as the engine publishes it, for what no demo can make. */
	private static ApprovalRequested requested(RequestId id, Set<UUID> eligible, Quorum quorum) {
		Instant now = Instant.now();
		ApprovalPolicy policy = new ApprovalPolicy(new QuorumRule.Count(2), Duration.ofMinutes(30), false, false);
		return new ApprovalRequested(id, SubjectRef.of("price-change", "live-" + id.value()), 3,
				new UserId(DemoUsers.REQUESTER), eligible.stream().map(UserId::new).collect(Collectors.toSet()), quorum,
				policy, now.plus(Duration.ofMinutes(30)), now, "Fiyat değişikliği", List.of());
	}

	/** A cleanup closed with the test's resources, so that its failure is added to the test's own as suppressed. */
	@FunctionalInterface
	private interface Cleanup extends AutoCloseable {

		@Override
		void close();

	}

	/** What a cleanup does, which may throw a checked exception. */
	@FunctionalInterface
	private interface Action {

		void run() throws Exception;

	}

	private static Cleanup afterwards(Action action) {
		return () -> {
			try {
				action.run();
			}
			catch (RuntimeException | Error e) {
				throw e;
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(e);
			}
			catch (Exception e) {
				throw new IllegalStateException(e);
			}
		};
	}

	record Added(String id, String username) {
	}

	/** An admin that another admin added, with their code, who logs in at once with the demo data. */
	private Added addAdmin() throws Exception {
		String username = "live-" + UUID.randomUUID().toString().substring(0, 8);
		String added = send(token("admin"), "POST", "/api/admin/users", "{\"displayName\":\"Ikinci Yönetici\","
				+ "\"username\":\"" + username + "\",\"email\":\"" + username + "@example.com\",\"phoneNumber\":"
				+ "\"+905550000123\",\"role\":\"ADMIN\",\"approvalLevel\":null}", demoCode("admin"));
		return new Added(read(added, "$.user.id"), username);
	}

	/** One admin more than a test needs is one too many for the database it shares. */
	private void closeAdmin(Added admin) throws Exception {
		call("admin", "POST", "/api/admin/users/" + admin.id() + "/close", null);
	}

	/** The code the demo shows beside the field, which the server accepts. */
	private String demoCode(String username) throws Exception {
		String code = JsonPath.read(call(username, "GET", "/api/auth/code/demo", null), "$.code");
		if (code == null) {
			// the codes of this step and of the next were used: what was used is forgotten, and the code asked for again
			DemoCodes.forget(username);
			code = JsonPath.read(call(username, "GET", "/api/auth/code/demo", null), "$.code");
		}
		assertThat(code).as("the demo code of %s", username).isNotNull();
		return code;
	}

	/** The message has come, whatever came before or after it. */
	private static void assertHeard(Live live, String message) {
		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(live.received()).contains(message));
	}

	/** No event called {@code name} has come, and none comes in the next half second. */
	private static void assertNone(Live live, String name) {
		await().during(Duration.ofMillis(500)).atMost(Duration.ofSeconds(5))
			.untilAsserted(() -> assertThat(live.received()).noneMatch(message -> message.startsWith(name + " ")));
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
		return send(bearer, method, path, json, null);
	}

	/** A call with a bearer token and, unless it is null, an admin's one-time code in the header that asks for it. */
	private String send(String bearer, String method, String path, String json, String code) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(uri(path))
			.header("Authorization", "Bearer " + bearer)
			.method(method, json == null ? BodyPublishers.noBody() : BodyPublishers.ofString(json));
		if (json != null) {
			request.header("Content-Type", "application/json");
		}
		if (code != null) {
			request.header(DemoCodes.HEADER, code);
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
		private final CountDownLatch ended = new CountDownLatch(1);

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

		/** The server ended the stream, as soon as it is told to. */
		void completes() throws InterruptedException {
			assertThat(ended.await(10, TimeUnit.SECONDS)).as("the stream ends").isTrue();
		}

		boolean completed() {
			return ended.getCount() == 0;
		}

		/** The stream is still open after half a second. */
		boolean stays() throws InterruptedException {
			return !ended.await(500, TimeUnit.MILLISECONDS);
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
			finally {
				ended.countDown();
			}
		}

		@Override
		public void close() {
			lines.close();
		}
	}
}

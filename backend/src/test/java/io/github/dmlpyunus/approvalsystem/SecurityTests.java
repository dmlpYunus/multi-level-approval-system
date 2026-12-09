package io.github.dmlpyunus.approvalsystem;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static io.github.dmlpyunus.approvalsystem.approval.CodeVerdict.ACCEPTED;
import static io.github.dmlpyunus.approvalsystem.approval.CodeVerdict.REFUSED;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.approval.CodeVerifier;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import io.github.dmlpyunus.approvalsystem.integration.DemoSystems;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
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
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MockMvcTester.MockMvcRequestBuilder;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Who may do what. See the Security section of the README. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SecurityTests {

	static final String ORDER = "{\"symbol\":\"GARAN\",\"side\":\"BUY\",\"quantity\":1000,\"price\":60.00}";

	@Autowired MockMvcTester mvc;
	@Autowired JwtEncoder jwt;
	@Autowired JdbcTemplate jdbc;
	@Autowired CodeVerifier codes;
	DemoLogin demo;

	@BeforeEach
	void setUp() {
		demo = new DemoLogin(mvc);
	}

	@Test
	void requestsWithoutATokenAreUnauthorized() {
		assertThat(mvc.get().uri("/api/orders")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void forgedTokensAreUnauthorized() {
		assertThat(mvc.get().uri("/api/orders").header(HttpHeaders.AUTHORIZATION, "Bearer not.a.token"))
			.hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void wrongPasswordsAreUnauthorized() {
		assertThat(demo.login("trader", "wrong")).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(demo.login("nobody", "demo")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void aPasswordOfMoreThanSeventyTwoBytesIsAWrongPassword() {
		// nobody can choose a password that long, so a longer one is wrong as any other is: not a 400, not a 500
		for (String password : List.of("x".repeat(73), "demo" + "x".repeat(100), "ş".repeat(37), "x".repeat(100_000))) {
			MvcTestResult refused = demo.login("trader", password);

			assertThat(refused).as("a password of %d characters", password.length()).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(refused).bodyJson().extractingPath("$.detail").isEqualTo("Wrong username or password");
		}
	}

	@Test
	void aNulInTheLoginIsABadRequest() {
		// PostgreSQL takes no NUL in text, so a username with one used to come back as a 401 with nothing in it
		for (String body : List.of("{\"username\":\"trader\\u0000\",\"password\":\"demo\"}",
				"{\"username\":\"\\u0000\",\"password\":\"demo\"}",
				"{\"username\":\"trader\",\"password\":\"de\\u0000mo\"}")) {
			MvcTestResult refused = mvc.post().uri("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content(body).exchange();

			assertThat(refused).as(body).hasStatus(HttpStatus.BAD_REQUEST);
		}
	}

	@Test
	void passwordsAreStoredAsBcryptHashes() {
		assertThat(jdbc.queryForObject("SELECT password_hash FROM app_user WHERE username = 'trader'", String.class))
			.startsWith("{bcrypt}$2");
	}

	@Test
	void expiredTokensAreUnauthorized() {
		Instant now = Instant.now();

		assertThat(mvc.get().uri("/api/orders").header(HttpHeaders.AUTHORIZATION,
				"Bearer " + traderToken(now.plusSeconds(600)))).hasStatusOk();
		assertThat(mvc.get().uri("/api/orders").header(HttpHeaders.AUTHORIZATION,
				"Bearer " + traderToken(now.minusSeconds(600)))).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void loginReturnsATokenAndWhoTheUserIs() {
		var result = demo.login("approver3", "demo");

		assertThat(result).hasStatusOk();
		assertThat(result).bodyJson().extractingPath("$.user.role").isEqualTo("APPROVER");
		assertThat(result).bodyJson().extractingPath("$.user.approvalLevel").isEqualTo(3);
		assertThat(result).bodyJson().extractingPath("$.user.displayName").isEqualTo("Zeynep Çelik");

		assertThat(mvc.get().uri("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + read(result, "$.accessToken")))
			.hasStatusOk()
			.bodyJson().extractingPath("$.username").isEqualTo("approver3");
	}

	@Test
	void tradersCannotDecide() {
		String requestId = demo.approvalRequestOfNewOrder(ORDER);

		assertThat(demo.as("trader", mvc.post().uri("/api/approvals/{id}/approve", requestId)))
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void tradersCannotSeeTheApprovalQueue() {
		assertThat(demo.as("trader", mvc.get().uri("/api/approvals/pending"))).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(demo.as("trader", mvc.get().uri("/api/approvals?status=PENDING_APPROVAL")))
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void approversCannotPlaceOrders() {
		assertThat(demo.as("approver5", mvc.post().uri("/api/orders").contentType(MediaType.APPLICATION_JSON).content(ORDER)))
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void requestersNeitherDecideNorPlaceOrders() {
		assertThat(demo.as("requester", mvc.get().uri("/api/approvals/pending"))).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(demo.as("requester", mvc.post().uri("/api/orders").contentType(MediaType.APPLICATION_JSON).content(ORDER)))
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void onlyAdminsCanBypass() {
		String requestId = demo.approvalRequestOfNewOrder(ORDER);
		// approver5's own code, which the engine would accept: nothing but the role is left to refuse the call, and
		// without the role check it would be a bypass
		String code = DemoCodes.current(demo, "approver5");

		MvcTestResult refused = demo.as("approver5", mvc.post().uri("/api/approvals/{id}/bypass", requestId)
			.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"I am in a hurry\",\"code\":\"" + code + "\"}"));

		assertThat(refused).hasStatus(HttpStatus.FORBIDDEN);
		// refused before the engine heard of it, so no violation of the engine's comes with it (the body is empty)
		assertThat(refused).bodyText().doesNotContain("violation");
		assertThat(demo.as("admin", mvc.get().uri("/api/approvals/{id}", requestId)))
			.bodyJson().extractingPath("$.status").isEqualTo("PENDING_APPROVAL");
	}

	@Test
	void onlyAdminsReadTheAuditTrail() {
		for (String user : new String[] { "trader", "approver5" }) {
			assertThat(demo.as(user, mvc.get().uri("/api/audit"))).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(demo.as(user, mvc.get().uri("/api/audit/check"))).hasStatus(HttpStatus.FORBIDDEN);
		}
		assertThat(demo.as("admin", mvc.get().uri("/api/audit"))).hasStatusOk();
		assertThat(demo.as("admin", mvc.get().uri("/api/audit/check")))
			.hasStatusOk()
			.bodyJson().extractingPath("$.intact").isEqualTo(true);
	}

	@Test
	void tradersSeeOnlyTheirOwnOrders() {
		String orderId = read(demo.as("trader", mvc.post().uri("/api/orders")
				.contentType(MediaType.APPLICATION_JSON).content(ORDER)), "$.id");

		assertThat(demo.as("trader2", mvc.get().uri("/api/orders/{id}", orderId))).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(demo.as("approver3", mvc.get().uri("/api/orders/{id}", orderId))).hasStatusOk();
	}

	@Test
	void theDemoCodeIsTheCallersOwn() {
		UserId approver5 = new UserId(DemoUsers.APPROVER_LEVEL_5);
		UserId approver4 = new UserId(DemoUsers.APPROVER_LEVEL_4);
		// The codes of the demo people belong to every test: start from a code no one has used, and leave one behind
		forgetWhatWasUsed(approver5, approver4);
		try {
			Instant before = Instant.now();
			MvcTestResult shown = demo.as("approver5", mvc.get().uri("/api/auth/code/demo"));
			Instant after = Instant.now();

			assertThat(shown).hasStatusOk();
			// a code is not kept by a browser or a proxy
			assertThat(shown.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
			String code = read(shown, "$.code");
			assertThat(code).matches("[0-9]{6}");
			assertEndsTheStepOfTheAnswer(read(shown, "$.validUntil"), before, after);

			assertThat(codes.verify(approver4, code)).isEqualTo(REFUSED);
			assertThat(codes.verify(approver5, code)).isEqualTo(ACCEPTED);
		}
		finally {
			forgetWhatWasUsed(approver5, approver4);
		}
	}

	@Test
	void theDemoShowsTheNextCodeAfterOneIsUsed() {
		UserId approver5 = new UserId(DemoUsers.APPROVER_LEVEL_5);
		forgetWhatWasUsed(approver5);
		try {
			String shown = read(demo.as("approver5", mvc.get().uri("/api/auth/code/demo")), "$.code");
			assertThat(codes.verify(approver5, shown)).isEqualTo(ACCEPTED);

			// The code that was used would be refused: the screen is given the code of the next step, which the
			// server accepts in advance. This holds whether or not the step turned between the calls.
			String next = read(demo.as("approver5", mvc.get().uri("/api/auth/code/demo")), "$.code");
			assertThat(codes.verify(approver5, next)).isEqualTo(ACCEPTED);
		}
		finally {
			forgetWhatWasUsed(approver5);
		}
	}

	@Test
	void theDemoShowsNoCodeUntilTheStepTurns() {
		UserId approver5 = new UserId(DemoUsers.APPROVER_LEVEL_5);
		forgetWhatWasUsed(approver5);
		try {
			// No code can be accepted before the step turns: the last one used is the next step's. A step well ahead
			// stands for it, so that the step turning during the test changes nothing.
			jdbc.update("UPDATE user_code SET last_step = ? WHERE user_id = ?", Instant.now().getEpochSecond() / 30 + 10,
					approver5.value());

			Instant before = Instant.now();
			MvcTestResult shown = demo.as("approver5", mvc.get().uri("/api/auth/code/demo"));
			Instant after = Instant.now();

			// still there, with no code, and the screen asks again when the step ends
			assertThat(shown).hasStatusOk();
			assertThat(shown).bodyJson().extractingPath("$.code").isNull();
			assertEndsTheStepOfTheAnswer(read(shown, "$.validUntil"), before, after);
		}
		finally {
			forgetWhatWasUsed(approver5);
		}
	}

	@Test
	void theDemoCodeIsForPeopleWhoHaveOne() {
		assertThat(mvc.get().uri("/api/auth/code/demo")).hasStatus(HttpStatus.UNAUTHORIZED);
		// traders and requesters have no code
		assertThat(demo.as("trader", mvc.get().uri("/api/auth/code/demo"))).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(demo.as("requester", mvc.get().uri("/api/auth/code/demo"))).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(demo.as("admin", mvc.get().uri("/api/auth/code/demo"))).hasStatusOk();
	}

	@Test
	void theConfigTellsTheDemo() {
		assertThat(mvc.get().uri("/api/config")).hasStatusOk().bodyJson().isStrictlyEqualTo("{\"demo\":true}");
	}

	@Test
	void thePasswordIsNotChangedWithTheDemoData() {
		// the demo accounts are shared: one visitor could lock the others out
		MvcTestResult refused = demo.as("trader", mvc.post().uri("/api/auth/password")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"current\":\"demo\",\"password\":\"a-password-of-my-own\"}"));

		assertThat(refused).hasStatus(HttpStatus.CONFLICT);
		assertThat(refused).bodyJson().extractingPath("$.detail").isEqualTo("Not available with the demo data.");
		assertThat(refused).bodyJson().extractingPath("$.reason").isEqualTo("DEMO_DATA");
		assertThat(demo.login("trader", "demo")).hasStatusOk();
		assertThat(demo.login("trader", "a-password-of-my-own")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void theDemoPeopleHaveNothingToSetUp() {
		// they log in with their roles at once, no step before them
		MvcTestResult login = demo.login("approver5", "demo");
		assertThat(login).hasStatusOk();
		assertThat(login).bodyJson().doesNotHavePath("$.setup");
		assertThat(demo.as("approver5", mvc.get().uri("/api/approvals/pending"))).hasStatusOk();

		// and their codes are linked already
		MvcTestResult linked = demo.as("approver5", mvc.post().uri("/api/auth/code/setup"));
		assertThat(linked).hasStatus(HttpStatus.CONFLICT);
		assertThat(linked).bodyJson().extractingPath("$.reason").isEqualTo("CODE_LINKED");
		assertThat(demo.as("admin", mvc.post().uri("/api/auth/code/setup"))).hasStatus(HttpStatus.CONFLICT);
	}

	@Test
	void theDemoTradersAndRequestersHaveNoPhoneToLink() {
		// they give no code, so there is nothing to set up for them: the demo accounts are shared, and a row written
		// for one of them by whoever visits would be written for everyone
		for (String person : List.of("trader", "trader2", "requester", "requester2")) {
			MvcTestResult setup = demo.as(person, mvc.post().uri("/api/auth/code/setup"));
			assertThat(setup).as("setup for %s", person).hasStatus(HttpStatus.CONFLICT);
			assertThat(setup).bodyJson().extractingPath("$.detail").isEqualTo("Only approvers and admins link a phone.");
			assertThat(setup).bodyJson().extractingPath("$.reason").isEqualTo("CODE_NOT_FOR_ROLE");

			MvcTestResult confirmation = demo.as(person, mvc.post().uri("/api/auth/code/confirm")
				.contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"123456\"}"));
			assertThat(confirmation).as("confirmation for %s", person).hasStatus(HttpStatus.CONFLICT);
		}

		assertThat(jdbc.queryForObject("SELECT count(*) FROM user_code WHERE user_id IN (?, ?, ?, ?)", Integer.class,
				DemoUsers.TRADER, DemoUsers.TRADER_2, DemoUsers.REQUESTER, DemoUsers.REQUESTER_2)).isZero();
	}

	@Test
	void aTokenWithoutRolesOpensOnlyTheStepsOfTheFirstLoginWhateverItCarries() {
		// Roles are what a token needs for anything else: not a claim of a certain name, which a token can lack, and
		// not a certain kind of principal. These carry the setup claim, another claim, an empty list of roles, nothing.
		String order = "/api/orders/" + UUID.randomUUID();
		for (String token : List.of(tokenWith(null, null), tokenWith("setup", "PASSWORD"), tokenWith("setup", "CODE"),
				tokenWith("step", "PASSWORD"), tokenWith("roles", List.of()))) {
			assertThat(get(order, token)).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(get("/api/users", token)).hasStatus(HttpStatus.FORBIDDEN);
			// the live stream asks for no role either, and would stream until the token expires
			assertThat(mvc.get().uri("/api/live").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
				.exchange(Duration.ofSeconds(3))).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(get("/api/auth/me", token)).hasStatusOk();
		}

		// the same person with a role is not refused: there is no such order
		assertThat(get(order, tokenWith("roles", List.of("TRADER")))).hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void theErrorDispatchOfAnyCallerIsLetThrough() {
		// What the container does after a failure that nobody expected: it dispatches the request to the error page, as an
		// ERROR dispatch, and that page is not a call anyone made. The caller holds a setup token, roles, or nothing.
		for (String token : Arrays.asList(null, tokenWith("setup", "PASSWORD"), tokenWith("roles", List.of("TRADER")))) {
			MockMvcRequestBuilder dispatch = mvc.get().uri("/error")
				.requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 503)
				.with(request -> {
					request.setDispatcherType(DispatcherType.ERROR);
					return request;
				});
			if (token != null) {
				dispatch.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
			}

			// answered by the error page itself, with the status the failure had
			assertThat(dispatch).as("a caller with %s", token == null ? "no token" : "a token")
				.hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
		}

		// a call to the same address is a call, and is refused as any other
		assertThat(mvc.get().uri("/error")).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(get("/error", tokenWith("setup", "PASSWORD"))).hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void apiDocsArePublicAndDescribeBearerTokens() {
		assertThat(mvc.get().uri("/v3/api-docs"))
			.hasStatusOk()
			.bodyText().contains("/api/orders", "/api/auth/login", "bearer");
	}

	@Test
	void apiDocsDescribeTheSystemKeyScheme() {
		MvcTestResult docs = mvc.get().uri("/v3/api-docs").exchange();

		assertThat(docs).hasStatusOk();
		assertThat(docs).bodyJson().extractingPath("$.components.securitySchemes.systemKey").asMap()
			.containsEntry("type", "http")
			.containsEntry("scheme", "bearer")
			.containsEntry("bearerFormat", "mlas_…")
			.containsEntry("description", "The key of a connected system, for /api/requests");
		// Users' tokens stay the default for everything else
		assertThat(docs).bodyJson().extractingPath("$.security[*].bearer").asArray().hasSize(1);
		assertThat(docs).bodyJson().extractingPath("$.security[*].systemKey").asArray().isEmpty();
	}

	/** The web app's types are generated from the docs: a login and each step of the first login answer in one shape. */
	@Test
	void apiDocsTypeWhatALoginAndTheStepsOfTheFirstLoginAnswer() {
		MvcTestResult docs = mvc.get().uri("/v3/api-docs").exchange();

		assertThat(docs).hasStatusOk();
		for (String path : List.of("/api/auth/login", "/api/auth/password", "/api/auth/code/confirm")) {
			assertThat(docs).as(path).bodyJson()
				.extractingPath("$.paths['" + path + "'].post.responses['200'].content['*/*'].schema['$ref']")
				.isEqualTo("#/components/schemas/LoginResponse");
		}
		assertThat(docs).bodyJson().extractingPath("$.components.schemas.LoginResponse.properties").asMap()
			.containsOnlyKeys("accessToken", "tokenType", "expiresAt", "user", "setup");
		assertThat(docs).bodyJson().extractingPath("$.components.schemas.LoginResponse.properties.setup.enum")
			.asArray().containsExactly("PASSWORD", "CODE");
	}

	@Test
	void theRequestsApiTakesSystemKeysOnly() {
		assertSystemKeyRequired(mvc.get().uri("/api/requests/nothing-here"));
		assertSystemKeyRequired(mvc.get().uri("/api/requests"));
		assertSystemKeyRequired(mvc.get().uri("/api/requests/nothing-here")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + demo.token("trader")));
		assertSystemKeyRequired(mvc.get().uri("/api/requests/nothing-here")
			.header(HttpHeaders.AUTHORIZATION, "Bearer mlas_unknown"));

		// A system key gets through to Spring MVC, which answers for what it finds there
		assertThat(mvc.get().uri("/api/requests/nothing-here")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + DemoSystems.PRICE_CHANGES_KEY))
			.hasStatus(HttpStatus.NOT_FOUND);
		// and opens nothing outside /api/requests
		assertThat(mvc.get().uri("/api/approvals/pending")
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + DemoSystems.PRICE_CHANGES_KEY))
			.hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void aClosedSystemsKeyIsRefusedLikeAnUnknownOne() {
		// connected and closed as an admin does it: there is no other way in
		MvcTestResult added = demo.withCode("admin", mvc.post().uri("/api/admin/systems")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"Test\",\"requestTypeTr\":\"Test talebi\",\"code\":\"test-"
					+ UUID.randomUUID().toString().substring(0, 8) + "\"}"));
		assertThat(added).hasStatus(HttpStatus.CREATED);
		String authorization = "Bearer " + read(added, "$.key");

		assertThat(mvc.get().uri("/api/requests/nothing-here").header(HttpHeaders.AUTHORIZATION, authorization))
			.hasStatus(HttpStatus.NOT_FOUND);

		assertThat(demo.as("admin", mvc.post().uri("/api/admin/systems/{id}/close", read(added, "$.system.id"))))
			.hasStatus(HttpStatus.NO_CONTENT);

		assertSystemKeyRequired(mvc.get().uri("/api/requests/nothing-here")
			.header(HttpHeaders.AUTHORIZATION, authorization));
	}

	/** The answer to a call without a valid system key: 401, and a problem that says what is needed. */
	private static void assertSystemKeyRequired(MockMvcRequestBuilder request) {
		assertThat(request)
			.hasStatus(HttpStatus.UNAUTHORIZED)
			.hasHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
			.hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
			.bodyJson().extractingPath("$.detail").isEqualTo("A valid system key is required.");
	}

	/** The end of the 30-second step that an answer between {@code before} and {@code after} was worked out in. */
	private static void assertEndsTheStepOfTheAnswer(String validUntil, Instant before, Instant after) {
		Instant end = Instant.parse(validUntil);
		assertThat(end.getEpochSecond() % 30).isZero();
		assertThat(end).isAfter(before).isBeforeOrEqualTo(after.plusSeconds(30));
	}

	/** Makes the codes of these people ones that no one has used, and no wrong code was tried on. */
	private void forgetWhatWasUsed(UserId... people) {
		for (UserId person : people) {
			jdbc.update("UPDATE user_code SET last_step = NULL, failures = 0, locked_until = NULL WHERE user_id = ?",
					person.value());
		}
	}

	private MvcTestResult get(String path, String token) {
		return mvc.get().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange();
	}

	/** A token for the demo trader that carries the claim given, if any, and no other: it is signed with the key. */
	private String tokenWith(String claim, Object value) {
		return TestTokens.signed(jwt, DemoUsers.TRADER, Instant.now(), claim == null ? Map.of() : Map.of(claim, value));
	}

	/** A token for the demo trader, signed with the application's key, that expires at {@code expiresAt}. */
	private String traderToken(Instant expiresAt) {
		return TestTokens.signed(jwt, DemoUsers.TRADER, expiresAt.minusSeconds(600),
				Map.of("roles", List.of("TRADER")));
	}
}

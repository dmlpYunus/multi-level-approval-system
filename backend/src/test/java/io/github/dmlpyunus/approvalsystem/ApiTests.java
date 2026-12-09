package io.github.dmlpyunus.approvalsystem;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The REST API from the outside, logged in as the demo users. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ApiTests {

	static final String LEVEL_3_ORDER = "{\"symbol\":\"GARAN\",\"side\":\"BUY\",\"quantity\":1000,\"price\":60.00}";
	// 5,000 x 60.00 = 300,000 TL: level 4, where an approval asks for the approver's one-time code
	static final String LEVEL_4_ORDER = "{\"symbol\":\"GARAN\",\"side\":\"BUY\",\"quantity\":5000,\"price\":60.00}";

	@Autowired MockMvcTester mvc;
	@Autowired ApprovalService approvals;
	@Autowired JdbcTemplate jdbc;
	DemoLogin demo;

	@BeforeEach
	void setUp() {
		demo = new DemoLogin(mvc);
	}

	@Test
	void anOrderIsApprovedThroughTheApi() {
		// 1,000 x 60.00 = 60,000 TL: level 3, two approvals from approvers at level 3 or above
		MvcTestResult placed = placeOrder(LEVEL_3_ORDER);
		assertThat(placed).hasStatus(HttpStatus.CREATED);
		assertThat(placed).bodyJson().extractingPath("$.status").isEqualTo("PENDING_APPROVAL");
		String orderId = read(placed, "$.id");
		String requestId = read(staffView(orderId), "$.approvalRequestId");

		assertThat(demo.as("approver3", mvc.get().uri("/api/approvals/pending")))
			.hasStatusOk()
			.bodyJson().extractingPath("$[*].id").asArray().contains(requestId);
		assertThat(demo.as("approver2", mvc.get().uri("/api/approvals/pending")))
			.hasStatusOk()
			.bodyJson().extractingPath("$[*].id").asArray().doesNotContain(requestId);

		assertThat(demo.as("approver5", mvc.post().uri("/api/approvals/{id}/approve", requestId)))
			.hasStatus(HttpStatus.NO_CONTENT);
		assertThat(demo.as("approver3", mvc.post().uri("/api/approvals/{id}/approve", requestId)))
			.hasStatus(HttpStatus.NO_CONTENT);

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
				assertThat(demo.as("trader", mvc.get().uri("/api/orders/{id}", orderId)))
					.bodyJson().extractingPath("$.status").isEqualTo("APPROVED"));
	}

	@Test
	void anApproverMayGiveAReason() {
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_3_ORDER);

		assertThat(demo.as("approver4", mvc.post().uri("/api/approvals/{id}/reject", requestId)
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Position check needed.\"}")))
			.hasStatus(HttpStatus.NO_CONTENT);
		assertThat(demo.as("approver5", mvc.post().uri("/api/approvals/{id}/approve", requestId)))
			.hasStatus(HttpStatus.NO_CONTENT);
	}

	@Test
	void aReasonLongerThan500CharactersIsRefused() {
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_3_ORDER);

		assertThat(demo.as("approver4", mvc.post().uri("/api/approvals/{id}/approve", requestId)
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + "x".repeat(501) + "\"}")))
			.hasStatus(HttpStatus.BAD_REQUEST);
	}

	/**
	 * Every reason is at most 500 characters and has no NUL, which PostgreSQL takes in no text, and every code at most 32
	 * characters: what is out of bounds is a 400, before a code is looked at, and so before one is used up or counted.
	 */
	@Test
	void aReasonOrACodeOutOfBoundsIsABadRequest() {
		String atACodeLevel = requestAt(4);
		String code = DemoCodes.current(demo, "approver5");
		Map<String, Object> approverBefore = DemoCodes.stateOf("approver5");
		String adminCode = DemoCodes.current(demo, "admin");
		Map<String, Object> adminBefore = DemoCodes.stateOf("admin");
		String tooLong = "x".repeat(501);
		String withNul = "Position\\u0000check";
		String longCode = " ".repeat(27) + code;

		for (String body : List.of(decision(tooLong, code), decision(withNul, code), decision(null, longCode))) {
			assertThat(demo.as("approver5", mvc.post().uri("/api/approvals/{id}/approve", atACodeLevel)
					.contentType(MediaType.APPLICATION_JSON).content(body))).as(body).hasStatus(HttpStatus.BAD_REQUEST);
		}
		for (String body : List.of(decision(tooLong, adminCode), decision(withNul, adminCode),
				decision("Client called the desk", longCode))) {
			assertThat(demo.as("admin", mvc.post().uri("/api/approvals/{id}/bypass", atACodeLevel)
					.contentType(MediaType.APPLICATION_JSON).content(body))).as(body).hasStatus(HttpStatus.BAD_REQUEST);
		}
		for (String body : List.of(decision(tooLong, null), decision(withNul, null))) {
			assertThat(demo.as("approver4", mvc.post().uri("/api/approvals/{id}/reject", atACodeLevel)
					.contentType(MediaType.APPLICATION_JSON).content(body))).as(body).hasStatus(HttpStatus.BAD_REQUEST);
			assertThat(demo.as("admin", mvc.post().uri("/api/approvals/{id}/admin-reject", atACodeLevel)
					.contentType(MediaType.APPLICATION_JSON).content(body))).as(body).hasStatus(HttpStatus.BAD_REQUEST);
		}

		// no code was used up or counted, and nothing was decided
		assertThat(DemoCodes.stateOf("approver5")).isEqualTo(approverBefore);
		assertThat(DemoCodes.stateOf("admin")).isEqualTo(adminBefore);
		MvcTestResult seen = demo.as("admin", mvc.get().uri("/api/approvals/{id}", atACodeLevel));
		assertThat(seen).bodyJson().extractingPath("$.status").isEqualTo("PENDING_APPROVAL");
		assertThat(seen).bodyJson().extractingPath("$.votes").asArray().isEmpty();
		// a code with as much whitespace as the bound allows is still a code
		assertThat(approveWithCode("approver5", atACodeLevel, " ".repeat(26) + code)).hasStatus(HttpStatus.NO_CONTENT);
	}

	@Test
	void votesStayHiddenUntilTheApproverDecides() {
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_3_ORDER);
		decide("approver4", "approve", requestId, "Within the usual volume.");

		MvcTestResult seen = demo.as("approver5", mvc.get().uri("/api/approvals/{id}", requestId));

		assertThat(seen).hasStatusOk();
		assertThat(seen).bodyJson().extractingPath("$.approvals").isEqualTo(1);
		assertThat(seen).bodyJson().extractingPath("$.decidedByMe").isEqualTo(false);
		assertThat(seen).bodyJson().extractingPath("$.votes").isNull();
		assertThat(seen).bodyJson().extractingPath("$.eligibleApproverIds").isNull();
		assertThat(demo.as("approver5", mvc.get().uri("/api/approvals/pending")))
			.bodyJson().extractingPath("$[?(@.id == '" + requestId + "')].votes").asArray().containsOnlyNulls();
	}

	@Test
	void votesShowAfterTheApproverDecides() {
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_3_ORDER);
		decide("approver4", "approve", requestId, "Within the usual volume.");
		decide("approver5", "reject", requestId, null);

		MvcTestResult seen = demo.as("approver5", mvc.get().uri("/api/approvals/{id}", requestId));

		assertThat(seen).bodyJson().extractingPath("$.decidedByMe").isEqualTo(true);
		assertThat(seen).bodyJson().extractingPath("$.votes[*].reason").asArray()
			.containsExactly("Within the usual volume.", null);
		assertThat(seen).bodyJson().extractingPath("$.votes[*].verdict").asArray()
			.containsExactly("APPROVE", "REJECT");
	}

	@Test
	void adminsAlwaysSeeVotesAndEligibleApprovers() {
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_3_ORDER);
		decide("approver4", "approve", requestId, null);

		MvcTestResult seen = demo.as("admin", mvc.get().uri("/api/approvals/{id}", requestId));

		assertThat(seen).bodyJson().extractingPath("$.votes").asArray().hasSize(1);
		assertThat(seen).bodyJson().extractingPath("$.eligibleApproverIds").asArray().contains(
				"00000000-0000-0000-0000-000000000013", "00000000-0000-0000-0000-000000000014",
				"00000000-0000-0000-0000-000000000015");
		assertThat(seen).bodyJson().extractingPath("$.requesterId").isEqualTo("00000000-0000-0000-0000-000000000001");
		assertThat(seen).bodyJson().extractingPath("$.submittedAt").isNotNull();
	}

	@Test
	void anApproverListsWhatTheyDecided() {
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_3_ORDER);
		decide("approver4", "approve", requestId, "Fine.");
		String since = Instant.now().minus(Duration.ofHours(1)).toString();

		MvcTestResult mine = demo.as("approver4", mvc.get().uri("/api/approvals/decided?since={since}", since));

		assertThat(mine).hasStatusOk();
		assertThat(mine).bodyJson().extractingPath("$[*].id").asArray().contains(requestId);
		assertThat(mine).bodyJson().extractingPath("$[?(@.id == '" + requestId + "')].votes[*].reason").asArray()
			.containsExactly("Fine.");
		assertThat(demo.as("approver3", mvc.get().uri("/api/approvals/decided?since={since}", since)))
			.bodyJson().extractingPath("$[*].id").asArray().doesNotContain(requestId);
	}

	@Test
	void anApproverCannotReadARequestTheyAreNotAnApproverOf() {
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_3_ORDER);
		String unknown = UUID.randomUUID().toString();

		// approver2 is below level 3
		MvcTestResult refused = demo.as("approver2", mvc.get().uri("/api/approvals/{id}", requestId));
		MvcTestResult missing = demo.as("approver2", mvc.get().uri("/api/approvals/{id}", unknown));

		assertThat(refused).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(missing).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(refused).bodyJson().extractingPath("$.detail").isEqualTo(
				read(missing, "$.detail").replace(unknown, requestId));
	}

	@Test
	void anApproverReadsARequestTheyAreEligibleFor() {
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_3_ORDER);

		assertThat(demo.as("approver3", mvc.get().uri("/api/approvals/{id}", requestId))).hasStatusOk();
	}

	@Test
	void anApproverReadsARequestTheyDecidedAfterItLeftTheirQueue() {
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_3_ORDER);
		decide("approver4", "approve", requestId, null);
		decide("approver5", "approve", requestId, null);

		assertThat(demo.as("approver4", mvc.get().uri("/api/approvals/pending")))
			.bodyJson().extractingPath("$[*].id").asArray().doesNotContain(requestId);
		assertThat(demo.as("approver4", mvc.get().uri("/api/approvals/{id}", requestId))).hasStatusOk();
		// and one who was eligible but did not decide
		assertThat(demo.as("approver3", mvc.get().uri("/api/approvals/{id}", requestId))).hasStatusOk();
	}

	@Test
	void anAdminReadsAnyRequest() {
		String requestId = requestAt(5);

		assertThat(demo.as("admin", mvc.get().uri("/api/approvals/{id}", requestId))).hasStatusOk();
	}

	@Test
	void requesterContextOtherPendingHasNoApprovalRequestId() {
		placeOrder(LEVEL_3_ORDER);
		String orderId = read(placeOrder(LEVEL_3_ORDER), "$.id");

		MvcTestResult context = demo.as("approver5", mvc.get().uri("/api/orders/{id}/requester-context", orderId));

		assertThat(context).hasStatusOk();
		assertThat(context).bodyJson().extractingPath("$.otherPending").asArray().isNotEmpty();
		assertThat(context).bodyJson().extractingPath("$.otherPending[*].approvalRequestId").asArray()
			.allMatch(java.util.Objects::isNull);
	}

	@Test
	void staffListUsersWithTheirMemberSince() {
		MvcTestResult users = demo.as("approver5", mvc.get().uri("/api/users"));

		assertThat(users).hasStatusOk();
		assertThat(users).bodyJson().extractingPath("$[?(@.username == 'trader')].displayName").asArray()
			.containsExactly("Deniz Yılmaz");
		assertThat(users).bodyJson().extractingPath("$[?(@.username == 'trader')].memberSince").asArray()
			.containsExactly("2024-03-04T09:00:00Z");
	}

	@Test
	void tradersCannotListUsers() {
		assertThat(demo.as("trader", mvc.get().uri("/api/users"))).hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void theDemoRequestersLogIn() {
		MvcTestResult ayse = demo.login("requester", "demo");
		assertThat(ayse).hasStatusOk();
		assertThat(ayse).bodyJson().extractingPath("$.user.role").isEqualTo("REQUESTER");
		assertThat(ayse).bodyJson().extractingPath("$.user.displayName").isEqualTo("Ayşe Şahin");

		MvcTestResult burak = demo.login("requester2", "demo");
		assertThat(burak).hasStatusOk();
		assertThat(burak).bodyJson().extractingPath("$.user.role").isEqualTo("REQUESTER");
		assertThat(burak).bodyJson().extractingPath("$.user.displayName").isEqualTo("Burak Aksoy");
	}

	@Test
	void theDemoTraderHasAHistory() {
		// trader2: no other test settles their orders, so the last ten are still the ones the demo started with
		MvcTestResult mine = demo.as("trader2", mvc.get().uri("/api/orders"));

		assertThat(mine).bodyJson().extractingPath("$[?(@.symbol == 'KCHOL' && @.status == 'REJECTED')].closedAt")
			.asArray().hasSize(1);
		// the past orders that were approved went on to the exchange
		assertThat(mine).bodyJson().extractingPath("$[?(@.status == 'EXECUTED')]").asArray().hasSize(9);
	}

	@Test
	void anOrderOfTheDemoHistoryCannotBeCancelled() {
		// the oldest in trader2's list, one of the demo history
		String settled = read(demo.as("trader2", mvc.get().uri("/api/orders")), "$[-1].id");

		assertThat(demo.as("trader2", mvc.post().uri("/api/orders/{id}/cancel", settled))).hasStatus(HttpStatus.CONFLICT);
		assertThat(demo.as("trader", mvc.post().uri("/api/orders/{id}/cancel", settled))).hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void anAmountTooLargeToStoreIsRefused() {
		assertThat(placeOrder("{\"symbol\":\"THYAO\",\"side\":\"BUY\",\"quantity\":2000000000,\"price\":99999999.99}"))
			.hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void approversSeeWhoIsBehindAnOrder() {
		// Selin Arslan's demo history averages 85,622.00 TL; 1,000 x 285.50 is 3.33 times that
		String orderId = read(demo.as("trader2", mvc.post().uri("/api/orders").contentType(MediaType.APPLICATION_JSON)
			.content("{\"symbol\":\"THYAO\",\"side\":\"SELL\",\"quantity\":1000,\"price\":285.50}")), "$.id");

		MvcTestResult context = demo.as("approver5", mvc.get().uri("/api/orders/{id}/requester-context", orderId));

		assertThat(context).hasStatusOk();
		assertThat(context).bodyJson().extractingPath("$.requester.displayName").isEqualTo("Selin Arslan");
		assertThat(context).bodyJson().extractingPath("$.recent").asArray().hasSize(10);
		assertThat(context).bodyJson().extractingPath("$.averageAmount").isEqualTo(85622.00);
		assertThat(context).bodyJson().extractingPath("$.ratio").isEqualTo(3.33);
		assertThat(context).bodyJson().extractingPath("$.signals[*].code").asArray()
			.contains("RATIO_HIGH", "FIRST_ON_SYMBOL_SIDE").doesNotContain("ABOVE_LARGEST");
	}

	@Test
	void tradersCannotReadTheRequesterContext() {
		String orderId = read(placeOrder(LEVEL_3_ORDER), "$.id");

		assertThat(demo.as("trader", mvc.get().uri("/api/orders/{id}/requester-context", orderId)))
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void aSecondDecisionBySameApproverIsAConflict() {
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_3_ORDER);
		assertThat(demo.as("approver4", mvc.post().uri("/api/approvals/{id}/approve", requestId)))
			.hasStatus(HttpStatus.NO_CONTENT);

		MvcTestResult again = demo.as("approver4", mvc.post().uri("/api/approvals/{id}/reject", requestId));

		assertThat(again).hasStatus(HttpStatus.CONFLICT);
		assertThat(again).bodyJson().extractingPath("$.violation").isEqualTo("ALREADY_DECIDED");
	}

	@Test
	void anApproverCannotOpenOrDecideTheirOwnRequest() {
		String requestId = approvals.submit(SubjectRef.of("expense-claim", UUID.randomUUID().toString()), 1,
				new UserId(DemoUsers.APPROVER_LEVEL_4), "Approver's own request").value().toString();

		assertThat(demo.as("approver4", mvc.get().uri("/api/approvals/{id}", requestId))).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(demo.as("approver4", mvc.post().uri("/api/approvals/{id}/approve", requestId)))
			.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(demo.as("approver4", mvc.post().uri("/api/approvals/{id}/reject", requestId)))
			.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(demo.as("approver4", mvc.get().uri("/api/approvals/pending")))
			.bodyJson().extractingPath("$[*].id").asArray().doesNotContain(requestId);
		assertThat(demo.as("approver5", mvc.get().uri("/api/approvals/{id}", requestId))).hasStatusOk();
		assertThat(demo.as("admin", mvc.get().uri("/api/approvals/{id}", requestId))).hasStatusOk();
	}

	@Test
	void bypassNeedsAReason() {
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_3_ORDER);
		String code = DemoCodes.current(demo, "admin");

		assertThat(bypass("admin", requestId, "", code)).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(bypass("admin", requestId, "Client called the desk", code)).hasStatus(HttpStatus.NO_CONTENT);
	}

	@Test
	void aBypassNeedsTheAdminsCodeAtEveryLevel() {
		// level 3 asks its approvers for no code, and a bypass asks for one all the same
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_3_ORDER);
		String code = DemoCodes.current(demo, "admin");

		// a body without a code is not a bypass
		assertThat(demo.as("admin", mvc.post().uri("/api/approvals/{id}/bypass", requestId)
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Client called the desk\"}")))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertCodeRefused(bypass("admin", requestId, "Client called the desk", wrongCodeLike(code)));
		assertThat(demo.as("admin", mvc.get().uri("/api/approvals/{id}", requestId)))
			.bodyJson().extractingPath("$.status").isEqualTo("PENDING_APPROVAL");

		assertThat(bypass("admin", requestId, "Client called the desk", code)).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(demo.as("admin", mvc.get().uri("/api/approvals/{id}", requestId)))
			.bodyJson().extractingPath("$.status").isEqualTo("APPROVED");
	}

	@Test
	void aCodeCannotBeSkippedThroughTheApi() {
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_4_ORDER);

		// no body, a body with a reason alone, and an empty code: none of them is a code
		assertCodeRefused(demo.as("approver5", mvc.post().uri("/api/approvals/{id}/approve", requestId)));
		assertCodeRefused(demo.as("approver5", mvc.post().uri("/api/approvals/{id}/approve", requestId)
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"No code\"}")));
		assertCodeRefused(approveWithCode("approver5", requestId, ""));
		assertThat(demo.as("admin", mvc.get().uri("/api/approvals/{id}", requestId)))
			.bodyJson().extractingPath("$.approvals").isEqualTo(0);

		// the code is accepted as the screen shows it, in two groups of three
		assertThat(approveWithCode("approver5", requestId, grouped(DemoCodes.current(demo, "approver5"))))
			.hasStatus(HttpStatus.NO_CONTENT);
		assertThat(demo.as("admin", mvc.get().uri("/api/approvals/{id}", requestId)))
			.bodyJson().extractingPath("$.approvals").isEqualTo(1);
	}

	@Test
	void theSameCodeCannotApproveTwice() {
		String first = demo.approvalRequestOfNewOrder(LEVEL_4_ORDER);
		String second = demo.approvalRequestOfNewOrder(LEVEL_4_ORDER);
		String code = DemoCodes.current(demo, "approver5");

		assertThat(approveWithCode("approver5", first, code)).hasStatus(HttpStatus.NO_CONTENT);
		// a code that was used is refused each time it is tried, as used and not as wrong, and none of those tries counts
		// as a wrong code: five wrong ones would close code entry, and the fifth would answer 429
		for (int retry = 1; retry <= 5; retry++) {
			MvcTestResult used = approveWithCode("approver5", second, code);
			assertThat(used).as("retry %d", retry).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(used).bodyJson().extractingPath("$.violation").isEqualTo("CODE_USED");
		}

		// code entry is open, and the next code is accepted: the screen is shown it at once
		assertThat(approveWithCode("approver5", second, DemoCodes.current(demo, "approver5")))
			.hasStatus(HttpStatus.NO_CONTENT);
	}

	@Test
	void fiveWrongCodesAnswer429() {
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_4_ORDER);
		// the codes of the demo people belong to every test: start with no wrong code counted, and leave none
		DemoCodes.forget("approver4");
		String right = DemoCodes.current(demo, "approver4");
		String wrong = wrongCodeLike(right);
		try {
			for (int attempt = 1; attempt <= 4; attempt++) {
				assertCodeRefused(approveWithCode("approver4", requestId, wrong));
			}

			// the fifth wrong code in a row closes code entry, and the right code is not heard either
			MvcTestResult locked = approveWithCode("approver4", requestId, wrong);
			assertThat(locked).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
			assertThat(locked).bodyJson().extractingPath("$.violation").isEqualTo("CODE_LOCKED");
			// and says until when, as every answer while it is closed does
			DemoCodes.assertSaysUntilWhen(locked, "approver4");
			MvcTestResult stillLocked = approveWithCode("approver4", requestId, right);
			assertThat(stillLocked).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
			assertThat(stillLocked).bodyJson().extractingPath("$.violation").isEqualTo("CODE_LOCKED");
			DemoCodes.assertSaysUntilWhen(stillLocked, "approver4");
			assertThat(demo.as("admin", mvc.get().uri("/api/approvals/{id}", requestId)))
				.bodyJson().extractingPath("$.approvals").isEqualTo(0);
		}
		finally {
			DemoCodes.forget("approver4");
		}
	}

	/**
	 * A decision that cannot be made is refused before the code is checked (R40), as it was refused after it: the right
	 * code is not used up, and a wrong one is not counted. What the server remembers of the person's codes stays as it
	 * was.
	 */
	@Test
	void anApproverWhoIsNotEligibleKeepsTheirCode() {
		// approver3's level is 3, below the request's
		String requestId = requestAt(4);
		String code = DemoCodes.current(demo, "approver3");
		Map<String, Object> before = DemoCodes.stateOf("approver3");

		assertRefused(approveWithCode("approver3", requestId, code), HttpStatus.FORBIDDEN, "NOT_ELIGIBLE");
		assertRefused(approveWithCode("approver3", requestId, wrongCodeLike(code)), HttpStatus.FORBIDDEN,
				"NOT_ELIGIBLE");

		assertThat(DemoCodes.stateOf("approver3")).isEqualTo(before);
	}

	@Test
	void aRequestPastItsDeadlineTakesNoCode() {
		String requestId = requestAt(4);
		jdbc.update("UPDATE approval_request SET deadline = now() - interval '1 minute' WHERE id = ?::uuid", requestId);
		String approverCode = DemoCodes.current(demo, "approver5");
		String adminCode = DemoCodes.current(demo, "admin");
		Map<String, Object> approverBefore = DemoCodes.stateOf("approver5");
		Map<String, Object> adminBefore = DemoCodes.stateOf("admin");

		assertRefused(approveWithCode("approver5", requestId, approverCode), HttpStatus.CONFLICT, "DEADLINE_PASSED");
		assertRefused(approveWithCode("approver5", requestId, wrongCodeLike(approverCode)), HttpStatus.CONFLICT,
				"DEADLINE_PASSED");
		assertRefused(bypass("admin", requestId, "Client called the desk", adminCode), HttpStatus.CONFLICT,
				"DEADLINE_PASSED");
		assertRefused(bypass("admin", requestId, "Client called the desk", wrongCodeLike(adminCode)),
				HttpStatus.CONFLICT, "DEADLINE_PASSED");

		assertThat(DemoCodes.stateOf("approver5")).isEqualTo(approverBefore);
		assertThat(DemoCodes.stateOf("admin")).isEqualTo(adminBefore);
	}

	@Test
	void aDecidedRequestTakesNoCode() {
		String requestId = requestAt(4);
		// a majority of the approvers at level 4 or above: one approval leaves it pending
		assertThat(approveWithCode("approver4", requestId, DemoCodes.current(demo, "approver4")))
			.hasStatus(HttpStatus.NO_CONTENT);
		String again = DemoCodes.current(demo, "approver4");
		Map<String, Object> approver4Before = DemoCodes.stateOf("approver4");

		assertRefused(approveWithCode("approver4", requestId, again), HttpStatus.CONFLICT, "ALREADY_DECIDED");
		assertThat(DemoCodes.stateOf("approver4")).isEqualTo(approver4Before);

		// the admin rejects it for everyone
		assertThat(demo.as("admin", mvc.post().uri("/api/approvals/{id}/admin-reject", requestId)
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"No longer needed\"}")))
			.hasStatus(HttpStatus.NO_CONTENT);
		String approverCode = DemoCodes.current(demo, "approver5");
		String adminCode = DemoCodes.current(demo, "admin");
		Map<String, Object> approverBefore = DemoCodes.stateOf("approver5");
		Map<String, Object> adminBefore = DemoCodes.stateOf("admin");

		assertRefused(approveWithCode("approver5", requestId, approverCode), HttpStatus.CONFLICT, "NOT_PENDING");
		assertRefused(approveWithCode("approver5", requestId, wrongCodeLike(approverCode)), HttpStatus.CONFLICT,
				"NOT_PENDING");
		assertRefused(bypass("admin", requestId, "Client called the desk", adminCode), HttpStatus.CONFLICT,
				"NOT_PENDING");

		assertThat(DemoCodes.stateOf("approver5")).isEqualTo(approverBefore);
		assertThat(DemoCodes.stateOf("admin")).isEqualTo(adminBefore);
	}

	@Test
	void rejectingAtACodeLevelNeedsNoCode() {
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_4_ORDER);
		// this request does ask its approvers for a code
		assertThat(demo.as("admin", mvc.get().uri("/api/approvals/{id}", requestId)))
			.bodyJson().extractingPath("$.otpRequired").isEqualTo(true);

		assertThat(demo.as("approver4", mvc.post().uri("/api/approvals/{id}/reject", requestId)))
			.hasStatus(HttpStatus.NO_CONTENT);
		assertThat(demo.as("admin", mvc.get().uri("/api/approvals/{id}", requestId)))
			.bodyJson().extractingPath("$.rejections").isEqualTo(1);
	}

	@Test
	void anApproversOwnRequestIsNotFoundAtACodeLevelToo() {
		String requestId = approvals.submit(SubjectRef.of("expense-claim", UUID.randomUUID().toString()), 4,
				new UserId(DemoUsers.APPROVER_LEVEL_4), "Approver's own request").value().toString();

		// with a code and without one, it is not theirs to find, and no code is asked for
		assertThat(demo.as("approver4", mvc.post().uri("/api/approvals/{id}/approve", requestId)))
			.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(approveWithCode("approver4", requestId, "123456")).hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void anAdminCannotBypassTheirOwnRequestAndKeepsTheirCode() {
		String ownRequest = approvals.submit(SubjectRef.of("expense-claim", UUID.randomUUID().toString()), 1,
				new UserId(DemoUsers.ADMIN), "Admin's own request").value().toString();
		String code = DemoCodes.current(demo, "admin");

		MvcTestResult refused = bypass("admin", ownRequest, "Client called the desk", code);

		assertThat(refused).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(refused).bodyJson().extractingPath("$.violation").isEqualTo("OWN_REQUEST");
		assertThat(refused).bodyJson().extractingPath("$.detail").isEqualTo("An admin cannot bypass their own request");
		// the code was not asked for, so it is not used up: it bypasses another request
		String another = demo.approvalRequestOfNewOrder(LEVEL_3_ORDER);
		assertThat(bypass("admin", another, "Client called the desk", code)).hasStatus(HttpStatus.NO_CONTENT);
	}

	@Test
	void adminsSeeEveryPendingRequest() {
		String requestId = demo.approvalRequestOfNewOrder(LEVEL_3_ORDER);

		assertThat(demo.as("admin", mvc.get().uri("/api/approvals?status=PENDING_APPROVAL")))
			.hasStatusOk()
			.bodyJson().extractingPath("$[*].id").asArray().contains(requestId);
	}

	@Test
	void tradersDoNotSeeTheLevelButKnowWhenTheOrderIsDecided() {
		MvcTestResult placed = placeOrder(LEVEL_3_ORDER);

		assertThat(placed).bodyJson().doesNotHavePath("$.level");
		assertThat(placed).bodyJson().doesNotHavePath("$.approvalRequestId");
		assertThat(placed).bodyJson().hasPath("$.decideBy");
		assertThat(demo.as("trader", mvc.get().uri("/api/orders"))).bodyJson().doesNotHavePath("$[0].level");
	}

	@Test
	void staffSeeTheLevel() {
		String orderId = read(placeOrder(LEVEL_3_ORDER), "$.id");

		assertThat(staffView(orderId)).bodyJson().extractingPath("$.level").isEqualTo(3);
	}

	@Test
	void aLevelSentByTheTraderIsIgnored() {
		String orderId = read(
				placeOrder("{\"symbol\":\"GARAN\",\"side\":\"BUY\",\"quantity\":1000,\"price\":60.00,\"requestedLevel\":5}"),
				"$.id");

		assertThat(staffView(orderId)).bodyJson().extractingPath("$.level").isEqualTo(3);
	}

	@Test
	void invalidOrdersAreBadRequests() {
		assertThat(placeOrder("{\"symbol\":\"GARAN\",\"side\":\"BUY\",\"quantity\":0,\"price\":60.00}"))
			.hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void unknownOrdersAreNotFound() {
		assertThat(demo.as("trader", mvc.get().uri("/api/orders/{id}", UUID.randomUUID())))
			.hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void policiesAreListedForStaff() {
		assertThat(demo.as("admin", mvc.get().uri("/api/policies")))
			.hasStatusOk()
			.bodyJson().extractingPath("$[*].level").asArray().containsExactly(0, 1, 2, 3, 4, 5);
		assertThat(demo.as("approver3", mvc.get().uri("/api/policies"))).hasStatusOk();
	}

	@Test
	void tradersCannotReadThePolicies() {
		assertThat(demo.as("trader", mvc.get().uri("/api/policies"))).hasStatus(HttpStatus.FORBIDDEN);
	}

	private MvcTestResult staffView(String orderId) {
		return demo.as("admin", mvc.get().uri("/api/orders/{id}", orderId));
	}

	private void decide(String approver, String verdict, String requestId, String reason) {
		var request = mvc.post().uri("/api/approvals/{id}/" + verdict, requestId);
		if (reason != null) {
			request = request.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + reason + "\"}");
		}
		assertThat(demo.as(approver, request)).hasStatus(HttpStatus.NO_CONTENT);
	}

	private MvcTestResult approveWithCode(String approver, String requestId, String code) {
		return demo.as(approver, mvc.post().uri("/api/approvals/{id}/approve", requestId)
			.contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\"}"));
	}

	private MvcTestResult bypass(String admin, String requestId, String reason, String code) {
		return demo.as(admin, mvc.post().uri("/api/approvals/{id}/bypass", requestId)
			.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + reason + "\",\"code\":\"" + code + "\"}"));
	}

	/** A decision's body: a reason and a code, each left out when null. */
	private static String decision(String reason, String code) {
		List<String> fields = new ArrayList<>();
		if (reason != null) {
			fields.add("\"reason\":\"" + reason + "\"");
		}
		if (code != null) {
			fields.add("\"code\":\"" + code + "\"");
		}
		return "{" + String.join(",", fields) + "}";
	}

	/** A request at {@code level} that nobody here made, as a system files one. */
	private String requestAt(int level) {
		return approvals.submit(SubjectRef.of("expense-claim", UUID.randomUUID().toString()), level, UserId.random(),
				"A request at level " + level).value().toString();
	}

	/** Refused with {@code status} and the rule {@code violation}. */
	private static void assertRefused(MvcTestResult answer, HttpStatus status, String violation) {
		assertThat(answer).hasStatus(status);
		assertThat(answer).bodyJson().extractingPath("$.violation").isEqualTo(violation);
	}

	/** 403 and the violation CODE_REFUSED: the decision was not made because the code was missing or not accepted. */
	private static void assertCodeRefused(MvcTestResult answer) {
		assertThat(answer).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(answer).bodyJson().extractingPath("$.violation").isEqualTo("CODE_REFUSED");
	}

	/** A code as the screen shows it: three digits, a space, three digits. */
	private static String grouped(String code) {
		return code.substring(0, 3) + " " + code.substring(3);
	}

	/** Six digits that are not {@code code}: the last digit changed, which no neighbouring step is likely to show. */
	private static String wrongCodeLike(String code) {
		char last = code.charAt(code.length() - 1);
		return code.substring(0, code.length() - 1) + (char) ('0' + (last - '0' + 1) % 10);
	}

	private MvcTestResult placeOrder(String body) {
		return demo.as("trader", mvc.post().uri("/api/orders").contentType(MediaType.APPLICATION_JSON).content(body));
	}
}

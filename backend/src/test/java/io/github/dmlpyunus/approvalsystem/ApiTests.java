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
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** The REST API from the outside, logged in as the demo users. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ApiTests {

	static final String LEVEL_3_ORDER = "{\"symbol\":\"GARAN\",\"side\":\"BUY\",\"quantity\":1000,\"price\":60.00}";

	@Autowired MockMvcTester mvc;
	@Autowired ApprovalService approvals;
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

		assertThat(demo.as("admin", mvc.post().uri("/api/approvals/{id}/bypass", requestId)
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"\"}")))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(demo.as("admin", mvc.post().uri("/api/approvals/{id}/bypass", requestId)
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Client called the desk\"}")))
			.hasStatus(HttpStatus.NO_CONTENT);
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
		String orderId = read(placeOrder("{\"symbol\":\"GARAN\",\"side\":\"BUY\",\"quantity\":1000,\"price\":60.00,\"requestedLevel\":5}"), "$.id");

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

	private MvcTestResult placeOrder(String body) {
		return demo.as("trader", mvc.post().uri("/api/orders").contentType(MediaType.APPLICATION_JSON).content(body));
	}
}

package io.github.dmlpyunus.approvalsystem;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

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
import java.util.UUID;

/** The REST API from the outside, logged in as the demo users. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ApiTests {

	static final String LEVEL_3_ORDER = "{\"symbol\":\"GARAN\",\"side\":\"BUY\",\"quantity\":1000,\"price\":60.00}";

	@Autowired MockMvcTester mvc;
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
		assertThat(placed).bodyJson().extractingPath("$.level").isEqualTo(3);
		assertThat(placed).bodyJson().extractingPath("$.status").isEqualTo("PENDING_APPROVAL");
		String orderId = read(placed, "$.id");
		String requestId = read(placed, "$.approvalRequestId");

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
	void aSecondDecisionBySameApproverIsAConflict() {
		String requestId = read(placeOrder(LEVEL_3_ORDER), "$.approvalRequestId");
		assertThat(demo.as("approver4", mvc.post().uri("/api/approvals/{id}/approve", requestId)))
			.hasStatus(HttpStatus.NO_CONTENT);

		MvcTestResult again = demo.as("approver4", mvc.post().uri("/api/approvals/{id}/reject", requestId));

		assertThat(again).hasStatus(HttpStatus.CONFLICT);
		assertThat(again).bodyJson().extractingPath("$.violation").isEqualTo("ALREADY_DECIDED");
	}

	@Test
	void bypassNeedsAReason() {
		String requestId = read(placeOrder(LEVEL_3_ORDER), "$.approvalRequestId");

		assertThat(demo.as("admin", mvc.post().uri("/api/approvals/{id}/bypass", requestId)
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"\"}")))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(demo.as("admin", mvc.post().uri("/api/approvals/{id}/bypass", requestId)
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Client called the desk\"}")))
			.hasStatus(HttpStatus.NO_CONTENT);
	}

	@Test
	void adminsSeeEveryPendingRequest() {
		String requestId = read(placeOrder(LEVEL_3_ORDER), "$.approvalRequestId");

		assertThat(demo.as("admin", mvc.get().uri("/api/approvals?status=PENDING_APPROVAL")))
			.hasStatusOk()
			.bodyJson().extractingPath("$[*].id").asArray().contains(requestId);
	}

	@Test
	void loweringTheLevelIsABadRequest() {
		assertThat(placeOrder("{\"symbol\":\"GARAN\",\"side\":\"BUY\",\"quantity\":1000,\"price\":60.00,\"requestedLevel\":1}"))
			.hasStatus(HttpStatus.BAD_REQUEST);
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
	void policiesAreListed() {
		assertThat(demo.as("admin", mvc.get().uri("/api/policies")))
			.hasStatusOk()
			.bodyJson().extractingPath("$[*].level").asArray().containsExactly(0, 1, 2, 3, 4, 5);
	}

	private MvcTestResult placeOrder(String body) {
		return demo.as("trader", mvc.post().uri("/api/orders").contentType(MediaType.APPLICATION_JSON).content(body));
	}
}

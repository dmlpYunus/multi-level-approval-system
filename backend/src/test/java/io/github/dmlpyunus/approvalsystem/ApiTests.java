package io.github.dmlpyunus.approvalsystem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.io.UnsupportedEncodingException;
import java.time.Duration;
import java.util.UUID;

/** The REST API from the outside, with the demo users. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ApiTests {

	@Autowired MockMvcTester mvc;

	@Test
	void anOrderIsApprovedThroughTheApi() {
		// 1,000 x 60.00 = 60,000 TL: level 3, two approvals from approvers at level 3 or above
		MvcTestResult placed = placeOrder("{\"symbol\":\"GARAN\",\"side\":\"BUY\",\"quantity\":1000,\"price\":60.00}");
		assertThat(placed).hasStatus(HttpStatus.CREATED);
		assertThat(placed).bodyJson().extractingPath("$.level").isEqualTo(3);
		assertThat(placed).bodyJson().extractingPath("$.status").isEqualTo("PENDING_APPROVAL");
		String orderId = json(placed, "$.id");
		String requestId = json(placed, "$.approvalRequestId");

		assertThat(as(DemoUsers.APPROVER_LEVEL_3, mvc.get().uri("/api/approvals/pending")))
			.hasStatusOk()
			.bodyJson().extractingPath("$[*].id").asArray().contains(requestId);
		assertThat(as(DemoUsers.APPROVER_LEVEL_2, mvc.get().uri("/api/approvals/pending")))
			.hasStatusOk()
			.bodyJson().extractingPath("$[*].id").asArray().doesNotContain(requestId);

		assertThat(as(DemoUsers.APPROVER_LEVEL_5, mvc.post().uri("/api/approvals/{id}/approve", requestId)))
			.hasStatus(HttpStatus.NO_CONTENT);
		assertThat(as(DemoUsers.APPROVER_LEVEL_3, mvc.post().uri("/api/approvals/{id}/approve", requestId)))
			.hasStatus(HttpStatus.NO_CONTENT);

		await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
				assertThat(as(DemoUsers.TRADER, mvc.get().uri("/api/orders/{id}", orderId)))
					.bodyJson().extractingPath("$.status").isEqualTo("APPROVED"));
	}

	@Test
	void aSecondDecisionBySameApproverIsAConflict() {
		String requestId = json(placeOrder("{\"symbol\":\"GARAN\",\"side\":\"SELL\",\"quantity\":1000,\"price\":60.00}"),
				"$.approvalRequestId");
		as(DemoUsers.APPROVER_LEVEL_4, mvc.post().uri("/api/approvals/{id}/approve", requestId)).assertThat()
			.hasStatus(HttpStatus.NO_CONTENT);

		MvcTestResult again = as(DemoUsers.APPROVER_LEVEL_4, mvc.post().uri("/api/approvals/{id}/reject", requestId));

		assertThat(again).hasStatus(HttpStatus.CONFLICT);
		assertThat(again).bodyJson().extractingPath("$.violation").isEqualTo("ALREADY_DECIDED");
	}

	@Test
	void tradersCannotApproveTheirOwnOrders() {
		String requestId = json(placeOrder("{\"symbol\":\"GARAN\",\"side\":\"BUY\",\"quantity\":1000,\"price\":60.00}"),
				"$.approvalRequestId");

		MvcTestResult result = as(DemoUsers.TRADER, mvc.post().uri("/api/approvals/{id}/approve", requestId));

		assertThat(result).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(result).bodyJson().extractingPath("$.violation").isEqualTo("OWN_REQUEST");
	}

	@Test
	void bypassNeedsAReason() {
		String requestId = json(placeOrder("{\"symbol\":\"GARAN\",\"side\":\"BUY\",\"quantity\":1000,\"price\":60.00}"),
				"$.approvalRequestId");

		assertThat(as(DemoUsers.ADMIN, mvc.post().uri("/api/approvals/{id}/bypass", requestId)
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"\"}")))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(as(DemoUsers.ADMIN, mvc.post().uri("/api/approvals/{id}/bypass", requestId)
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Client called the desk\"}")))
			.hasStatus(HttpStatus.NO_CONTENT);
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
		assertThat(as(DemoUsers.TRADER, mvc.get().uri("/api/orders/{id}", UUID.randomUUID())))
			.hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void callerMustIdentifyThemselves() {
		assertThat(mvc.get().uri("/api/orders")).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void policiesAreListed() {
		assertThat(as(DemoUsers.ADMIN, mvc.get().uri("/api/policies")))
			.hasStatusOk()
			.bodyJson().extractingPath("$[*].level").asArray().containsExactly(0, 1, 2, 3, 4, 5);
	}

	@Test
	void apiIsDocumented() {
		assertThat(mvc.get().uri("/v3/api-docs"))
			.hasStatusOk()
			.bodyText().contains("/api/orders", "/api/approvals/{id}/approve");
	}

	private MvcTestResult placeOrder(String body) {
		return as(DemoUsers.TRADER, mvc.post().uri("/api/orders").contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private static MvcTestResult as(UUID user, MockMvcTester.MockMvcRequestBuilder request) {
		return request.header("X-User-Id", user.toString()).exchange();
	}

	private static String json(MvcTestResult result, String path) {
		try {
			return JsonPath.read(result.getResponse().getContentAsString(), path).toString();
		}
		catch (UnsupportedEncodingException e) {
			throw new IllegalStateException(e);
		}
	}
}

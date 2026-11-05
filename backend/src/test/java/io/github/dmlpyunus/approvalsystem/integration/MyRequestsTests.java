package io.github.dmlpyunus.approvalsystem.integration;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static io.github.dmlpyunus.approvalsystem.integration.DemoSystems.PRICE_CHANGES_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;

import io.github.dmlpyunus.approvalsystem.DemoLogin;
import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import io.github.dmlpyunus.approvalsystem.integration.ConnectedSystems.RegisteredSystem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What a requester reads of their requests, and what the people who decide read of the request types, over the API,
 * with the key of a demo system. The database is shared with the other tests: every test sends its requests under
 * ids of its own and looks for them among the others, and the request types of the other tests' systems are there too.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MyRequestsTests {

	/** What a requester is shown of a request: nothing about how it is decided. */
	static final List<String> SHOWN = List.of("requestId", "type", "kind", "title", "status", "submittedAt",
			"decideBy");

	@Autowired MockMvcTester mvc;
	@Autowired ApprovalService approvals;
	@Autowired ConnectedSystems systems;
	@Autowired SystemAdministration administration;
	DemoLogin demo;

	@BeforeEach
	void setUp() {
		demo = new DemoLogin(mvc);
	}

	@Test
	void aRequesterSeesTheirRequestsAndNothingOfTheApproval() {
		String waitingId = fresh();
		String withdrawnId = fresh();
		MvcTestResult waiting = send(waitingId, "Kulaklık indirimi %20");
		MvcTestResult withdrawn = send(withdrawnId, "Kulaklık indirimi %25");
		assertThat(waiting).hasStatus(HttpStatus.CREATED);
		assertThat(withdrawn).hasStatus(HttpStatus.CREATED);
		assertThat(cancel(withdrawnId)).hasStatus(HttpStatus.NO_CONTENT);
		String waitingRequest = read(waiting, "$.requestId");
		String withdrawnRequest = read(withdrawn, "$.requestId");

		MvcTestResult mine = demo.as("requester2", mvc.get().uri("/api/my-requests"));

		assertThat(mine).hasStatusOk();
		// The one that waits comes first, though the cancelled one was sent after it
		assertThat(mine).bodyJson().extractingPath("$[*].requestId").asArray()
			.containsSubsequence(waitingRequest, withdrawnRequest);
		// Whatever the list holds, no item says more than this: no level, no counts, no approvers, no reasons
		assertThat(mine).bodyJson().extractingPath("$[*]").asArray().isNotEmpty()
			.allSatisfy(item -> assertThat(item).asInstanceOf(MAP)
				.satisfies(shown -> assertThat(shown.keySet()).isSubsetOf(SHOWN)));
		// The one that waits has the time by which it must be decided, the one that was cancelled has not
		assertThat(mine).bodyJson().extractingPath("$[?(@.requestId == '" + waitingRequest + "')]").asArray()
			.singleElement().asInstanceOf(MAP)
			.containsOnlyKeys("requestId", "type", "kind", "title", "status", "submittedAt", "decideBy")
			.containsEntry("type", "price-change")
			.containsEntry("kind", "Fiyat değişikliği")
			.containsEntry("title", "Kulaklık indirimi %20")
			.containsEntry("status", "PENDING_APPROVAL")
			// as the system was told
			.containsEntry("decideBy", read(waiting, "$.decideBy"));
		assertThat(mine).bodyJson().extractingPath("$[?(@.requestId == '" + withdrawnRequest + "')]").asArray()
			.singleElement().asInstanceOf(MAP)
			.containsOnlyKeys("requestId", "type", "kind", "title", "status", "submittedAt")
			.containsEntry("type", "price-change")
			.containsEntry("kind", "Fiyat değişikliği")
			.containsEntry("title", "Kulaklık indirimi %25")
			.containsEntry("status", "CANCELLED");
	}

	@Test
	void aTypeNoSystemSendsHasNoKind() {
		// Not through a system: the gate holds requests about subjects of any type
		RequestId claim = approvals.submit(SubjectRef.of("expense-claim", fresh()), 1,
				new UserId(DemoUsers.REQUESTER_2), "Taksi fişi");

		MvcTestResult mine = demo.as("requester2", mvc.get().uri("/api/my-requests"));

		assertThat(mine).hasStatusOk();
		assertThat(mine).bodyJson().extractingPath("$[?(@.requestId == '" + claim.value() + "')]").asArray()
			.singleElement().asInstanceOf(MAP)
			.containsOnlyKeys("requestId", "type", "title", "status", "submittedAt", "decideBy")
			.containsEntry("type", "expense-claim")
			.containsEntry("title", "Taksi fişi");
	}

	@Test
	void onlyRequestersHaveTheList() {
		for (String user : List.of("trader", "approver5", "admin")) {
			assertThat(demo.as(user, mvc.get().uri("/api/my-requests"))).as(user).hasStatus(HttpStatus.FORBIDDEN);
		}
		assertThat(mvc.get().uri("/api/my-requests")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void requestTypesNameEverySystem() {
		MvcTestResult types = demo.as("requester", mvc.get().uri("/api/request-types"));

		assertThat(types).hasStatusOk();
		// The systems the other tests registered are there too, so the demo ones are looked for, not counted
		assertThat(types).bodyJson().extractingPath("$[?(@.type == 'price-change')]").asArray()
			.containsExactly(
					Map.of("type", "price-change", "name", "Fiyat değişikliği", "system", "Online mağaza"));
		assertThat(types).bodyJson().extractingPath("$[?(@.type == 'announcement')]").asArray()
			.containsExactly(Map.of("type", "announcement", "name", "Toplu duyuru", "system", "Duyuru sistemi"));
		// The people who decide read the names too, and nobody else does
		assertThat(demo.as("approver5", mvc.get().uri("/api/request-types"))).hasStatusOk();
		assertThat(demo.as("admin", mvc.get().uri("/api/request-types"))).hasStatusOk();
		assertThat(demo.as("trader", mvc.get().uri("/api/request-types"))).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(mvc.get().uri("/api/request-types")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void requestTypesComeByTheNameOfTheirSystemAndClosedSystemsAreNamedToo() {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		// "Aaa" sorts before the demo systems, "Zzz" after them
		RegisteredSystem closed = systems.register("Aaa kapalı sistem " + suffix, "Kapalı talep " + suffix,
				"test-a" + suffix, null);
		administration.close(DemoUsers.ADMIN, closed.id());
		systems.register("Zzz son sistem " + suffix, "Son talep " + suffix, "test-z" + suffix, null);

		MvcTestResult types = demo.as("admin", mvc.get().uri("/api/request-types"));

		assertThat(types).hasStatusOk();
		assertThat(types).bodyJson().extractingPath("$[*].system").asArray().containsSubsequence(
				"Aaa kapalı sistem " + suffix, "Duyuru sistemi", "Online mağaza", "Zzz son sistem " + suffix);
		// The requests of a closed system go on, and they keep their name
		assertThat(types).bodyJson().extractingPath("$[?(@.type == 'test-a" + suffix + "')]").asArray()
			.containsExactly(Map.of("type", "test-a" + suffix, "name", "Kapalı talep " + suffix,
					"system", "Aaa kapalı sistem " + suffix));
	}

	/** A request for requester2 from the price-change system. At level 3 it takes two approvers of level 3 or above. */
	private MvcTestResult send(String id, String title) {
		return mvc.post().uri("/api/requests")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + PRICE_CHANGES_KEY)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"id\":\"" + id + "\",\"level\":3,\"requestedBy\":\"requester2\",\"title\":\"" + title + "\"}")
			.exchange();
	}

	private MvcTestResult cancel(String id) {
		return mvc.post().uri("/api/requests/{id}/cancel", id)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + PRICE_CHANGES_KEY)
			.exchange();
	}

	private static String fresh() {
		return "t-" + UUID.randomUUID();
	}
}

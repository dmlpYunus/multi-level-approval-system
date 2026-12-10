package io.github.dmlpyunus.approvalsystem.policy;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static io.github.dmlpyunus.approvalsystem.LockWaits.awaitAWaiterBehindThisTransaction;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.DemoCodes;
import io.github.dmlpyunus.approvalsystem.DemoLogin;
import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * An admin changes the rule of a level through the API, and the audit trail keeps what it was and what it became.
 * Every test changes level 3 only, and the database is shared with the other tests: level 3 goes back to what it was
 * after each of them, straight in the database, so that putting it back leaves nothing in the trail. The admin changes
 * a rule with the code the demo shows them, which every change asks for.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PolicyEditorTests {

	// 1,000 x 60.00 = 60,000 TL: level 3
	static final String LEVEL_3_ORDER = "{\"symbol\":\"GARAN\",\"side\":\"BUY\",\"quantity\":1000,\"price\":60.00}";

	static final String AUTO = "{\"type\":\"AUTO\"}";
	static final String COUNT_0 = "{\"type\":\"COUNT\",\"approvals\":0}";
	static final String COUNT_2 = "{\"type\":\"COUNT\",\"approvals\":2}";
	static final String COUNT_3 = "{\"type\":\"COUNT\",\"approvals\":3}";
	static final String MAJORITY = "{\"type\":\"MAJORITY\"}";

	@Autowired MockMvcTester mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired PolicyEditor editor;
	@Autowired TransactionTemplate transactions;
	DemoLogin demo;
	Map<String, Object> level3;

	@BeforeEach
	void setUp() {
		demo = new DemoLogin(mvc);
		level3 = jdbc.queryForMap("SELECT quorum_rule, quorum_rule_count, timeout_seconds, otp_required, sms_enabled "
				+ "FROM severity_policy WHERE level = 3");
	}

	@AfterEach
	void restoreLevel3() {
		jdbc.update("UPDATE severity_policy SET quorum_rule = ?, quorum_rule_count = ?, timeout_seconds = ?, "
				+ "otp_required = ?, sms_enabled = ? WHERE level = 3", level3.get("quorum_rule"),
				level3.get("quorum_rule_count"), level3.get("timeout_seconds"), level3.get("otp_required"),
				level3.get("sms_enabled"));
	}

	@Test
	void anAdminChangesALevelsRule() {
		MvcTestResult changed = change("admin", 3, rule(COUNT_3, 1200, true, false));

		assertThat(changed).hasStatusOk();
		assertThat(changed).bodyJson().extractingPath("$.level").isEqualTo(3);
		assertThat(changed).bodyJson().extractingPath("$.name").isEqualTo("Medium");
		assertThat(changed).bodyJson().extractingPath("$.policy")
			.isEqualTo(Map.of("quorum", Map.of("type", "COUNT", "approvals", 3), "timeout", "PT20M",
					"otpRequired", true, "smsEnabled", false));
		// the list shows it, and the levels the admin did not touch are as they were
		MvcTestResult listed = demo.as("admin", mvc.get().uri("/api/policies"));
		assertThat(listed).bodyJson().extractingPath("$[?(@.level == 3)].policy.quorum.approvals").asArray()
			.containsExactly(3);
		assertThat(listed).bodyJson().extractingPath("$[?(@.level == 3)].policy.timeout").asArray()
			.containsExactly("PT20M");
		assertThat(listed).bodyJson().extractingPath("$[?(@.level == 3)].policy.otpRequired").asArray()
			.containsExactly(true);
		assertThat(listed).bodyJson().extractingPath("$[?(@.level == 2)].policy.quorum.approvals").asArray()
			.containsExactly(1);

		MvcTestResult trail = demo.as("admin", mvc.get().uri("/api/audit?limit=1"));
		assertThat(trail).hasStatusOk();
		assertThat(trail).bodyJson().extractingPath("$[0].action").isEqualTo("RULE_CHANGED");
		assertThat(trail).bodyJson().extractingPath("$[0].subject").isEqualTo(Map.of("type", "level", "id", "3"));
		assertThat(trail).bodyJson().extractingPath("$[0].title").isEqualTo("Medium");
		assertThat(trail).bodyJson().extractingPath("$[0].actorId").isEqualTo("00000000-0000-0000-0000-000000000099");
		assertThat(trail).bodyJson().extractingPath("$[0].requestId").isNull();
		assertThat(trail).bodyJson().extractingPath("$[0].changes").asArray().containsExactly(
				Map.of("field", "quorum", "before", "COUNT 2", "after", "COUNT 3"),
				Map.of("field", "timeoutSeconds", "before", "1800", "after", "1200"),
				Map.of("field", "otpRequired", "before", "false", "after", "true"));
	}

	@Test
	void eachChangedFieldIsRecordedAndNoOtherOne() {
		assertThat(change("admin", 3, rule(MAJORITY, 1800, false, true))).hasStatusOk();

		MvcTestResult trail = demo.as("admin", mvc.get().uri("/api/audit?limit=1"));
		assertThat(trail).bodyJson().extractingPath("$[0].action").isEqualTo("RULE_CHANGED");
		assertThat(trail).bodyJson().extractingPath("$[0].changes").asArray().containsExactly(
				Map.of("field", "quorum", "before", "COUNT 2", "after", "MAJORITY"),
				Map.of("field", "smsEnabled", "before", "false", "after", "true"));
	}

	@Test
	void anUnchangedSaveRecordsNothing() {
		long end = endOfTrail();

		// what level 3 has today
		MvcTestResult saved = change("admin", 3, rule(COUNT_2, 1800, false, false));

		assertThat(saved).hasStatusOk();
		assertThat(saved).bodyJson().extractingPath("$.policy.quorum.approvals").isEqualTo(2);
		assertThat(endOfTrail()).isEqualTo(end);
	}

	@Test
	void aRuleChangeLeavesPendingRequestsAlone() {
		String waiting = requestOfNewOrder();
		assertThat(request(waiting)).bodyJson().extractingPath("$.level").isEqualTo(3);
		assertThat(request(waiting)).bodyJson().extractingPath("$.requiredApprovals").isEqualTo(2);

		assertThat(change("admin", 3, rule(COUNT_3, 1800, false, false))).hasStatusOk();

		// the request that was waiting keeps the rule it was made under: two approvals are enough for it ...
		assertThat(request(waiting)).bodyJson().extractingPath("$.requiredApprovals").isEqualTo(2);
		approve("approver3", waiting);
		assertThat(request(waiting)).bodyJson().extractingPath("$.status").isEqualTo("PENDING_APPROVAL");
		approve("approver4", waiting);
		assertThat(request(waiting)).bodyJson().extractingPath("$.status").isEqualTo("APPROVED");

		// ... and the next one is made under the new rule: it needs three
		String next = requestOfNewOrder();
		assertThat(request(next)).bodyJson().extractingPath("$.requiredApprovals").isEqualTo(3);
		approve("approver3", next);
		approve("approver4", next);
		assertThat(request(next)).bodyJson().extractingPath("$.status").isEqualTo("PENDING_APPROVAL");
		approve("approver5", next);
		assertThat(request(next)).bodyJson().extractingPath("$.status").isEqualTo("APPROVED");
	}

	/**
	 * Two admins save level 3 at the same moment: the first commits only once the second is waiting behind it, so the
	 * two overlap every time. The second then replaces what the first made, not what the first replaced, and the trail
	 * says so.
	 */
	@Test
	void concurrentChangesRecordWhatEachOneReplaced() throws Exception {
		PolicyChange toThreeApprovals = new PolicyChange(new QuorumRule.Count(3), 1800, false, false);
		PolicyChange toMajority = new PolicyChange(new QuorumRule.Majority(), 1800, false, false);
		List<Future<PolicyView>> second = new ArrayList<>();
		try (ExecutorService admins = Executors.newSingleThreadExecutor()) {
			transactions.executeWithoutResult(first -> {
				editor.change(DemoUsers.ADMIN, 3, toThreeApprovals);
				second.add(admins.submit(() -> editor.change(DemoUsers.ADMIN, 3, toMajority)));
				awaitAWaiterBehindThisTransaction(jdbc);
			});
			second.getFirst().get(30, TimeUnit.SECONDS);
		}

		// the latest entry is the second change, the one before it the first: the second replaced what the first made
		assertThat(demo.as("admin", mvc.get().uri("/api/audit?limit=50")))
			.bodyJson().extractingPath("$[?(@.action == 'RULE_CHANGED' && @.subject.id == '3')].changes[0]").asArray()
			.startsWith(Map.of("field", "quorum", "before", "COUNT 3", "after", "MAJORITY"),
					Map.of("field", "quorum", "before", "COUNT 2", "after", "COUNT 3"));
	}

	/**
	 * A stolen password alone does not weaken a level: changing a rule asks for the admin's one-time code, in the
	 * X-One-Time-Code header. No code, or a blank one, is no attempt and is not counted; a wrong one is. A right code
	 * is used up, and the same code again is told as used.
	 */
	@Test
	void aRuleIsChangedOnlyWithTheAdminsCode() {
		DemoCodes.forget("admin");
		try {
			String code = DemoCodes.current(demo, "admin");
			long end = endOfTrail();
			String toOne = rule("{\"type\":\"COUNT\",\"approvals\":1}", 1800, false, false);

			DemoCodes.assertRefusedFor(changeWith(null, 3, toOne), "CODE_REFUSED");
			DemoCodes.assertRefusedFor(changeWith(" ", 3, toOne), "CODE_REFUSED");
			assertThat(DemoCodes.stateOf("admin")).containsEntry("failures", 0).containsEntry("last_step", null);
			DemoCodes.assertRefusedFor(changeWith(DemoCodes.wrongLike(code), 3, toOne), "CODE_REFUSED");
			assertThat(DemoCodes.stateOf("admin")).containsEntry("failures", 1);

			// the rule is as it was, and nothing was recorded
			assertThat(approvalsOfLevel3()).isEqualTo(2);
			assertThat(endOfTrail()).isEqualTo(end);

			assertThat(changeWith(code, 3, rule(COUNT_3, 1800, false, false))).hasStatusOk();
			assertThat(approvalsOfLevel3()).isEqualTo(3);
			// the code counted once
			DemoCodes.assertRefusedFor(changeWith(code, 3, toOne), "CODE_USED");
			assertThat(approvalsOfLevel3()).isEqualTo(3);
			assertThat(endOfTrail()).isEqualTo(end + 1);
		}
		finally {
			DemoCodes.forget("admin");
		}
	}

	/**
	 * A change that cannot be made is refused for that before the code is looked at, so a right code is not used up and
	 * a wrong one is not counted. A code of more than 32 characters is a 400, before it is looked at.
	 */
	@Test
	void aChangeThatCannotBeMadeTakesNoCode() {
		DemoCodes.forget("admin");
		try {
			String code = DemoCodes.current(demo, "admin");
			Map<String, Object> before = DemoCodes.stateOf("admin");

			for (String sent : List.of(code, DemoCodes.wrongLike(code))) {
				assertThat(changeWith(sent, 0, rule(COUNT_2, 600, false, false))).hasStatus(HttpStatus.CONFLICT);
				assertThat(changeWith(sent, 9, rule(COUNT_3, 600, false, false))).hasStatus(HttpStatus.NOT_FOUND);
				assertThat(changeWith(sent, 3, rule(AUTO, 600, false, false))).hasStatus(HttpStatus.BAD_REQUEST);
				assertThat(changeWith(sent, 3, rule(COUNT_3, 59, false, false))).hasStatus(HttpStatus.BAD_REQUEST);
			}
			assertThat(changeWith(" ".repeat(27) + code, 3, rule(COUNT_3, 600, false, false)))
				.hasStatus(HttpStatus.BAD_REQUEST);

			assertThat(DemoCodes.stateOf("admin")).isEqualTo(before);
			// a code with as much whitespace as the bound allows is still a code
			assertThat(changeWith(" ".repeat(26) + code, 3, rule(COUNT_3, 600, false, false))).hasStatusOk();
		}
		finally {
			DemoCodes.forget("admin");
		}
	}

	/**
	 * A change that asks for the code opens transactions of its own, so that it holds no connection while the code is
	 * checked in another: a transaction of the caller is suspended, not joined, and its rollback undoes nothing.
	 */
	@Test
	void aChangeWithTheCodeDoesNotJoinTheCallersTransaction() {
		DemoCodes.forget("admin");
		try {
			String code = DemoCodes.current(demo, "admin");
			PolicyChange toThree = new PolicyChange(new QuorumRule.Count(3), 1800, false, false);

			transactions.executeWithoutResult(status -> {
				editor.change(DemoUsers.ADMIN, 3, toThree, code);
				status.setRollbackOnly();
			});

			assertThat(approvalsOfLevel3()).isEqualTo(3);
		}
		finally {
			DemoCodes.forget("admin");
		}
	}

	/** While the admin's code entry is closed, a rule is not changed, with the right code either: 429. */
	@Test
	void aClosedCodeEntryChangesNoRule() {
		DemoCodes.forget("admin");
		try {
			String code = DemoCodes.current(demo, "admin");
			jdbc.update("UPDATE user_code SET locked_until = now() + interval '5 minutes' WHERE user_id = ?",
					DemoUsers.ADMIN);

			MvcTestResult refused = changeWith(code, 3, rule(COUNT_3, 1800, false, false));
			DemoCodes.assertRefusedFor(refused, "CODE_LOCKED");
			DemoCodes.assertSaysUntilWhen(refused, "admin");

			assertThat(approvalsOfLevel3()).isEqualTo(2);
		}
		finally {
			DemoCodes.forget("admin");
		}
	}

	@Test
	void levelZeroCannotChange() {
		long end = endOfTrail();

		MvcTestResult refused = change("admin", 0, rule(COUNT_2, 600, false, false));

		assertThat(refused).hasStatus(HttpStatus.CONFLICT);
		assertThat(refused).bodyJson().extractingPath("$.detail").isEqualTo("Level 0 always passes without approval.");
		// not even to the rule it has
		assertThat(change("admin", 0, rule(AUTO, 600, false, false))).hasStatus(HttpStatus.CONFLICT);
		assertThat(demo.as("admin", mvc.get().uri("/api/policies")))
			.bodyJson().extractingPath("$[?(@.level == 0)].policy.quorum.type").asArray().containsExactly("AUTO");
		assertThat(endOfTrail()).isEqualTo(end);
	}

	@Test
	void limitsAreChecked() {
		long end = endOfTrail();

		// a time limit of 1 minute to 24 hours
		assertThat(change("admin", 3, rule(COUNT_3, 59, false, false))).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(change("admin", 3, rule(COUNT_3, 86_401, false, false))).hasStatus(HttpStatus.BAD_REQUEST);
		// a number of approvals of 1 at least, and a rule that asks for approvals above level 0
		assertThat(change("admin", 3, rule(COUNT_0, 600, false, false))).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(change("admin", 3, rule(AUTO, 600, false, false))).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(change("admin", 3, "{\"timeoutSeconds\":600,\"otpRequired\":false,\"smsEnabled\":false}"))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(change("admin", 3, rule("{\"type\":\"SOME\"}", 600, false, false))).hasStatus(HttpStatus.BAD_REQUEST);
		// the code and the SMS are said either way: a body without one would switch it off
		assertThat(change("admin", 3, "{\"quorum\":" + COUNT_3 + ",\"timeoutSeconds\":600,\"smsEnabled\":false}"))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(change("admin", 3, "{\"quorum\":" + COUNT_3 + ",\"timeoutSeconds\":600,\"otpRequired\":false}"))
			.hasStatus(HttpStatus.BAD_REQUEST);
		// a level that does not exist
		assertThat(change("admin", 9, rule(COUNT_3, 600, false, false))).hasStatus(HttpStatus.NOT_FOUND);

		assertThat(demo.as("admin", mvc.get().uri("/api/policies")))
			.bodyJson().extractingPath("$[?(@.level == 3)].policy.quorum.approvals").asArray().containsExactly(2);
		assertThat(endOfTrail()).isEqualTo(end);
	}

	@Test
	void theLimitsThemselvesAreAllowed() {
		assertThat(change("admin", 3, rule(COUNT_3, 60, false, false)))
			.hasStatusOk().bodyJson().extractingPath("$.policy.timeout").isEqualTo("PT1M");
		assertThat(change("admin", 3, rule("{\"type\":\"COUNT\",\"approvals\":1}", 86_400, false, false)))
			.hasStatusOk().bodyJson().extractingPath("$.policy.timeout").isEqualTo("PT24H");
	}

	@Test
	void onlyAdminsChangeRules() {
		long end = endOfTrail();
		String body = rule(COUNT_3, 600, false, false);

		// approver5 sends a code of their own, which would be accepted were the role not checked: the refusal is the
		// role's, and names no violation of a code
		MvcTestResult byApprover = demo.withCode("approver5", mvc.put().uri("/api/admin/policies/{level}", 3)
			.contentType(MediaType.APPLICATION_JSON).content(body));
		assertThat(byApprover).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(byApprover).bodyText().doesNotContain("violation");
		assertThat(demo.as("trader", mvc.put().uri("/api/admin/policies/{level}", 3)
			.contentType(MediaType.APPLICATION_JSON).content(body))).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(mvc.put().uri("/api/admin/policies/{level}", 3).contentType(MediaType.APPLICATION_JSON).content(body))
			.hasStatus(HttpStatus.UNAUTHORIZED);

		assertThat(demo.as("admin", mvc.get().uri("/api/policies")))
			.bodyJson().extractingPath("$[?(@.level == 3)].policy.quorum.approvals").asArray().containsExactly(2);
		assertThat(endOfTrail()).isEqualTo(end);
	}

	/** Changes the rule as the admin does, with the code the demo shows them. */
	private MvcTestResult change(String admin, int level, String body) {
		return demo.withCode(admin, mvc.put().uri("/api/admin/policies/{level}", level)
			.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	/** Changes the rule as the demo admin, with {@code code} in the header, or without the header when it is null. */
	private MvcTestResult changeWith(String code, int level, String body) {
		var request = mvc.put().uri("/api/admin/policies/{level}", level).contentType(MediaType.APPLICATION_JSON)
			.content(body);
		return demo.as("admin", code == null ? request : request.header(DemoCodes.HEADER, code));
	}

	/** How many approvals level 3 asks for now, as the database has it. */
	private Integer approvalsOfLevel3() {
		return jdbc.queryForObject("SELECT quorum_rule_count FROM severity_policy WHERE level = 3", Integer.class);
	}

	private static String rule(String quorum, long timeoutSeconds, boolean otpRequired, boolean smsEnabled) {
		return "{\"quorum\":" + quorum + ",\"timeoutSeconds\":" + timeoutSeconds + ",\"otpRequired\":" + otpRequired
				+ ",\"smsEnabled\":" + smsEnabled + "}";
	}

	/** Where the trail ends: nothing was recorded while this stays the same. */
	private long endOfTrail() {
		return jdbc.queryForObject("SELECT COALESCE(MAX(seq), 0) FROM audit_entry", Long.class);
	}

	/** A trader's order of 60,000 TL, and the approval request it waits under. */
	private String requestOfNewOrder() {
		String orderId = read(demo.as("trader", mvc.post().uri("/api/orders")
			.contentType(MediaType.APPLICATION_JSON).content(LEVEL_3_ORDER)), "$.id");
		return read(demo.as("admin", mvc.get().uri("/api/orders/{id}", orderId)), "$.approvalRequestId");
	}

	private MvcTestResult request(String id) {
		return demo.as("admin", mvc.get().uri("/api/approvals/{id}", id));
	}

	private void approve(String approver, String requestId) {
		assertThat(demo.as(approver, mvc.post().uri("/api/approvals/{id}/approve", requestId)))
			.hasStatus(HttpStatus.NO_CONTENT);
	}
}

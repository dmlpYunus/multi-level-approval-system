package io.github.dmlpyunus.approvalsystem;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The people the demo starts with, and what they make of the approval rules: the higher the level of a request, the
 * more approvals it needs. The database is shared with the other tests, so every request opened here is cancelled and
 * no one else's users are touched; the counts of the demo's own approvers are read out of those eligible.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DemoRosterTests {

	@Autowired ApprovalService approvals;
	@Autowired ApplicationContext context;
	@Autowired JdbcTemplate jdbc;
	final List<RequestId> opened = new ArrayList<>();

	@AfterEach
	void cancelWhatWasOpened() {
		opened.forEach(id -> approvals.cancel(id, new UserId(DemoUsers.REQUESTER)));
	}

	@Test
	void theRequiredApprovalsRiseWithTheLevel() {
		// the demo approvers eligible at each level: levels 1 and 2 six, level 3 five, level 4 four, level 5 three
		Map<Integer, Integer> demoEligible = Map.of(1, 6, 2, 6, 3, 5, 4, 4, 5, 3);
		// other tests add approvers and keep them, so the required count is checked against all who are eligible:
		// one at levels 1 and 2, two at level 3, a majority at level 4, all at level 5
		Map<Integer, Function<Integer, Integer>> rule = Map.of(1, n -> 1, 2, n -> 1, 3, n -> 2,
				4, n -> n / 2 + 1, 5, n -> n);

		demoEligible.forEach((level, demoCount) -> {
			RequestId id = open(level);
			Set<UUID> eligible = approvals.eligibleApprovers(id).stream().map(UserId::value)
				.collect(Collectors.toSet());

			assertThat(eligible).as("demo approvers eligible at level %d", level)
				.filteredOn(DemoUsers.ALL::contains).hasSize(demoCount);
			assertThat(approvals.view(id).requiredApprovals()).as("required approvals at level %d", level)
				.isEqualTo(rule.get(level).apply(eligible.size()));
		});
	}

	@Test
	void seedingAgainChangesNoOneAndAddsTheNewApprovers() throws Exception {
		String before = hashAndCode("approver5");

		Object seeder = context.getBean(Class.forName("io.github.dmlpyunus.approvalsystem.identity.DemoUserSeeder"));
		Method seed = Class.forName("io.github.dmlpyunus.approvalsystem.identity.DemoUserSeeder")
			.getDeclaredMethod("seed");
		seed.setAccessible(true);
		seed.invoke(seeder);

		assertThat(hashAndCode("approver5")).isEqualTo(before);
		assertThat(hashAndCode("approver5b")).isNotNull();
		assertThat(hashAndCode("approver5c")).isNotNull();
	}

	private RequestId open(int level) {
		RequestId id = approvals.submit(SubjectRef.of("demo-roster", UUID.randomUUID().toString()), level,
				new UserId(DemoUsers.REQUESTER), "Roster " + level);
		opened.add(id);
		return id;
	}

	/** The password hash and the code of a demo approver, as the database holds them; null if there is no code. */
	private String hashAndCode(String username) {
		List<String> rows = jdbc.query("SELECT u.password_hash || '/' || c.secret FROM app_user u "
				+ "JOIN user_code c ON c.user_id = u.id WHERE u.username = ?", (rs, i) -> rs.getString(1), username);
		return rows.isEmpty() ? null : rows.get(0);
	}
}

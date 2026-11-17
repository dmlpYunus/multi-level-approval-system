package io.github.dmlpyunus.approvalsystem;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalView;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import java.util.UUID;

/**
 * The people the demo starts with, and what they make of the approval rules: the higher the level of a request, the
 * more approvals it needs. The database is shared with the other tests, so every request opened here is cancelled.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DemoRosterTests {

	@Autowired ApprovalService approvals;
	@Autowired ApplicationContext context;
	@Autowired JdbcTemplate jdbc;
	final List<RequestId> opened = new ArrayList<>();
	List<UUID> setAside = List.of();

	/** Other tests add approvers and keep them, so for the count of the demo's own approvers those wait aside. */
	@BeforeEach
	void setOtherApproversAside() {
		setAside = jdbc.queryForList("SELECT id FROM app_user WHERE active AND approval_level IS NOT NULL", UUID.class)
			.stream().filter(id -> !DemoUsers.ALL.contains(id)).toList();
		setAside.forEach(id -> jdbc.update("UPDATE app_user SET active = FALSE WHERE id = ?", id));
	}

	@AfterEach
	void cancelWhatWasOpenedAndBringTheOthersBack() {
		opened.forEach(id -> approvals.cancel(id, new UserId(DemoUsers.REQUESTER)));
		setAside.forEach(id -> jdbc.update("UPDATE app_user SET active = TRUE WHERE id = ?", id));
	}

	@Test
	void theRequiredApprovalsRiseWithTheLevel() {
		// eligible approvers, then approvals required: levels 1 and 2 need one of six, level 3 two of five,
		// level 4 a majority of four, level 5 all three
		Map<Integer, int[]> expected = Map.of(1, new int[] { 6, 1 }, 2, new int[] { 6, 1 }, 3, new int[] { 5, 2 },
				4, new int[] { 4, 3 }, 5, new int[] { 3, 3 });

		expected.forEach((level, counts) -> {
			ApprovalView view = approvals.view(open(level));

			assertThat(new int[] { view.eligibleApprovers(), view.requiredApprovals() })
				.as("eligible approvers and required approvals at level %d", level)
				.containsExactly(counts);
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

package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApproverDirectory;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;

import java.util.UUID;

/** Hierarchical eligibility, see docs/business-rules.md section 2. */
@ApplicationModuleTest
@Import(TestcontainersConfiguration.class)
class DirectoryOfApproversTests {

	@Autowired ApproverDirectory directory;
	@Autowired AppUserRepository users;

	@Test
	void approversAtTheLevelOrAboveAreEligible() {
		AppUser level2 = users.save(approver(2));
		AppUser level3 = users.save(approver(3));
		AppUser level5 = users.save(approver(5));

		assertThat(directory.approversAtOrAbove(3))
			.contains(idOf(level3), idOf(level5))
			.doesNotContain(idOf(level2));
	}

	@Test
	void inactiveApproversAreNotEligible() {
		AppUser away = approver(5);
		away.deactivate();
		users.save(away);

		assertThat(directory.approversAtOrAbove(1)).doesNotContain(idOf(away));
	}

	@Test
	void tradersAreNeverApprovers() {
		AppUser trader = users.save(AppUser.trader(unique("trader"), "Trader", "t@example.com", "+905550000001"));

		assertThat(directory.approversAtOrAbove(0)).doesNotContain(idOf(trader));
	}

	private static AppUser approver(int level) {
		return AppUser.approver(unique("approver"), "Approver " + level, "a@example.com", "+905550000002", level);
	}

	private static String unique(String prefix) {
		return prefix + "-" + UUID.randomUUID();
	}

	private static UserId idOf(AppUser user) {
		return user.id();
	}
}

package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApproverDirectory;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.secrets.SecretCipher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.ApplicationModuleTest;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Hierarchical eligibility, see docs/business-rules.md section 2, and the one-time code an approver needs to be
 * eligible at all. The people here are saved straight to the database, so each gets the code they need.
 */
@ApplicationModuleTest(extraIncludes = { "policy", "secrets" })
@Import(TestcontainersConfiguration.class)
class DirectoryOfApproversTests {

	@Autowired ApproverDirectory directory;
	@Autowired AppUserRepository users;
	@Autowired OneTimeCodes codes;
	@Autowired SecretCipher cipher;
	@Autowired JdbcTemplate jdbc;

	final List<UserId> linkedInTheTest = new ArrayList<>();

	@AfterEach
	void takeTheCodesAway() {
		// The database is shared: an approver who kept a code would stay eligible for the requests of every later test
		linkedInTheTest.forEach(codes::reset);
	}

	@Test
	void approversAtTheLevelOrAboveAreEligible() {
		AppUser level2 = linked(approver(2));
		AppUser level3 = linked(approver(3));
		AppUser level5 = linked(approver(5));

		assertThat(directory.approversAtOrAbove(3))
			.contains(idOf(level3), idOf(level5))
			.doesNotContain(idOf(level2));
	}

	@Test
	void inactiveApproversAreNotEligible() {
		AppUser away = approver(5);
		away.deactivate();
		linked(away);

		assertThat(directory.approversAtOrAbove(1)).doesNotContain(idOf(away));
	}

	@Test
	void tradersAreNeverApprovers() {
		AppUser trader = linked(AppUser.trader(unique("trader"), "Trader", "t@example.com", "+905550000001"));

		assertThat(directory.approversAtOrAbove(0)).doesNotContain(idOf(trader));
	}

	@Test
	void anApproverWithoutALinkedCodeIsNotEligible() {
		AppUser withoutCode = users.save(approver(5));
		AppUser waitingForTheFirstCode = users.save(approver(5));
		// a setup that was started and not confirmed: a secret without the moment it was linked
		jdbc.update("INSERT INTO user_code (user_id, secret) VALUES (?, ?)", waitingForTheFirstCode.id().value(),
				cipher.encrypt("JBSWY3DPEHPK3PXP"));
		AppUser linked = linked(approver(5));

		assertThat(directory.approversAtOrAbove(1))
			.contains(idOf(linked))
			.doesNotContain(idOf(withoutCode), idOf(waitingForTheFirstCode));

		// a reset takes the code away, and the approver is not eligible again until they link a new one
		codes.reset(idOf(linked));

		assertThat(directory.approversAtOrAbove(1)).doesNotContain(idOf(linked));

		codes.linkNow(idOf(linked));

		assertThat(directory.approversAtOrAbove(1)).contains(idOf(linked));
	}

	private AppUser linked(AppUser user) {
		AppUser saved = users.save(user);
		codes.linkNow(saved.id());
		linkedInTheTest.add(saved.id());
		return saved;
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

package io.github.dmlpyunus.approvalsystem;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalRuleViolation.Violation;
import io.github.dmlpyunus.approvalsystem.identity.LoginRefused;
import io.github.dmlpyunus.approvalsystem.identity.SetupRefused;
import io.github.dmlpyunus.approvalsystem.identity.UserRefused;
import io.github.dmlpyunus.approvalsystem.integration.SystemRefused;
import org.junit.jupiter.api.Test;

/**
 * The names of the reasons that a refusal carries in its problem details are the vocabulary of the web app: it words
 * each one itself, in each language, and never shows the English of the detail. A reason that is added needs its text
 * there, and one that is renamed is another reason to it, so a change of these names is made on purpose.
 * <p>
 * The names are kept in step by hand: the other half is {@code frontend/src/app/core/refusal.spec.ts}, which pins the
 * reasons that the web app has a text for. A new reason needs both of them, and its text in {@code tr.ts} and
 * {@code en.ts} (the {@code refusal.*} keys); neither test fails for what only the other one pins.
 */
class RefusalReasonsTest {

	@Test
	void theReasonsOfAUserRefusedAreTheOnesTheWebAppWords() {
		assertThat(UserRefused.Reason.values()).extracting(Enum::name)
			.containsExactly("USERNAME_TAKEN", "OWN_ACCOUNT", "LAST_ADMIN", "NO_PHONE_FOR_ROLE");
	}

	@Test
	void theReasonsOfASetupRefusedAreTheOnesTheWebAppWords() {
		assertThat(SetupRefused.Reason.values()).extracting(Enum::name)
			.containsExactly("NO_ACCOUNT", "DEMO_DATA", "WRONG_PASSWORD", "CODE_LINKED", "CODE_NOT_FOR_ROLE",
					"CODE_SETUP_RACE", "CODE_REFUSED", "CODE_USED", "CODE_LOCKED");
	}

	@Test
	void theReasonOfALoginRefusedIsTheOneTheLoginPageWords() {
		assertThat(LoginRefused.Reason.values()).extracting(Enum::name).containsExactly("ONE_TIME_PASSWORD_EXPIRED");
	}

	@Test
	void theReasonsOfASystemRefusedAreTheOnesTheWebAppWords() {
		assertThat(SystemRefused.Reason.values()).extracting(Enum::name)
			.containsExactly("CODE_TAKEN", "DEMO_DATA", "WEBHOOK_PRIVATE");
	}

	/**
	 * A one-time code that is not accepted is refused with the engine's violation, for a decision and for an admin's
	 * change alike: {@code code-problem.ts} words these three beside the field that holds the code.
	 */
	@Test
	void theViolationsOfACodeAreTheOnesTheCodeFieldWords() {
		assertThat(Violation.values()).extracting(Enum::name).contains("CODE_REFUSED", "CODE_USED", "CODE_LOCKED");
	}
}

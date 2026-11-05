package io.github.dmlpyunus.approvalsystem;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.identity.SetupRefused;
import io.github.dmlpyunus.approvalsystem.identity.UserRefused;
import io.github.dmlpyunus.approvalsystem.integration.SystemRefused;
import org.junit.jupiter.api.Test;

/**
 * The names of the reasons that a refusal carries in its problem details are the vocabulary of the web app: it words
 * each one itself, in each language, and never shows the English of the detail. A reason that is added needs its text
 * there, and one that is renamed is another reason to it, so a change of these names is made on purpose.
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
					"CODE_SETUP_RACE", "CODE_REFUSED", "CODE_LOCKED");
	}

	@Test
	void theReasonsOfASystemRefusedAreTheOnesTheWebAppWords() {
		assertThat(SystemRefused.Reason.values()).extracting(Enum::name).containsExactly("CODE_TAKEN", "DEMO_DATA");
	}
}

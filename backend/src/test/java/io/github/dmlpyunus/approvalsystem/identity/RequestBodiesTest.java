package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.identity.AuthController.Credentials;
import io.github.dmlpyunus.approvalsystem.identity.SetupController.CodeConfirmation;
import io.github.dmlpyunus.approvalsystem.identity.SetupController.PasswordChange;
import org.junit.jupiter.api.Test;

/**
 * What a request body prints when it is logged. Spring MVC logs the bodies it reads at DEBUG level, and these hold
 * passwords and codes, which must not be written in clear.
 */
class RequestBodiesTest {

	@Test
	void theCredentialsPrintTheUsernameAndNotThePassword() {
		String printed = new Credentials("ada.lovelace", "a-password-nobody-may-read").toString();

		assertThat(printed).contains("ada.lovelace").doesNotContain("a-password-nobody-may-read");
	}

	@Test
	void aPasswordChangePrintsNeitherPassword() {
		String printed = new PasswordChange("the-password-until-now", "the-password-from-now-on").toString();

		assertThat(printed).doesNotContain("the-password-until-now", "the-password-from-now-on");
	}

	@Test
	void aCodeConfirmationPrintsNotTheCode() {
		String printed = new CodeConfirmation("482 913").toString();

		assertThat(printed).doesNotContain("482", "913");
	}
}

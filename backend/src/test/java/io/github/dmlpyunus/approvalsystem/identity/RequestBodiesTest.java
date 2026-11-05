package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.identity.AuthController.Credentials;
import io.github.dmlpyunus.approvalsystem.identity.SetupController.CodeConfirmation;
import io.github.dmlpyunus.approvalsystem.identity.SetupController.PasswordChange;
import io.github.dmlpyunus.approvalsystem.identity.UserAdminController.ResetPassword;
import io.github.dmlpyunus.approvalsystem.identity.UserAdministration.AddedUser;
import org.junit.jupiter.api.Test;

import java.util.UUID;

/**
 * What a request body prints when it is logged, and the answers that hand over a one-time password. Spring MVC logs the
 * bodies it reads, and the ones it writes, at DEBUG level, and these hold passwords and codes, which must not be
 * written in clear.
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

	@Test
	void anAddedUserPrintsNotTheirOneTimePassword() {
		UserAdminView user = new UserAdminView(UUID.randomUUID(), "ada.lovelace", "Ada Lovelace", "ada@example.com",
				"+905550000100", Role.TRADER, null, true, false, false);

		String printed = new AddedUser(user, "k7mq-2xte-p9rw-hn4c").toString();

		assertThat(printed).contains("ada.lovelace").doesNotContain("k7mq", "2xte", "p9rw", "hn4c");
	}

	@Test
	void aResetPasswordPrintsNotTheOneTimePassword() {
		String printed = new ResetPassword("k7mq-2xte-p9rw-hn4c").toString();

		assertThat(printed).doesNotContain("k7mq", "2xte", "p9rw", "hn4c");
	}
}

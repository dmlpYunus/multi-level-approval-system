package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

/** What the five values of the first admin must be, before anything is created. */
class FirstAdminTest {

	static final String PASSWORD = "the-first-password";

	@Test
	void fiveValidValuesHaveNoProblems() {
		assertThat(FirstAdmin.problems("first.admin", PASSWORD, "Ada Admin", "ada@example.com", "+905550000100"))
			.isEmpty();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { " ", "          " })
	void aPasswordThatIsMissingIsSaidSo(String missing) {
		assertThat(FirstAdmin.problems("first.admin", missing, "Ada Admin", "ada@example.com", "+905550000100"))
			.containsExactly("the password is missing");
	}

	@Test
	void aPasswordHasTenToOneHundredAndTwentyEightCharacters() {
		assertThat(UserRules.PASSWORD_MIN).isEqualTo(10);
		assertThat(UserRules.PASSWORD_MAX).isEqualTo(128);

		// the rule of PasswordChange: a short first password lets whoever knows it take the account before its owner
		assertThat(problemsWith("123456789")).containsExactly("the password must be 10 to 128 characters");
		assertThat(problemsWith("p".repeat(129))).containsExactly("the password must be 10 to 128 characters");
		assertThat(problemsWith("1234567890")).isEmpty();
		assertThat(problemsWith("p".repeat(128))).isEmpty();
	}

	@Test
	void everyProblemIsToldAtOnce() {
		assertThat(FirstAdmin.problems("", "short", "", "", "")).containsExactly("the username is missing",
				"the name is missing", "the e-mail address is missing", "the phone number is missing",
				"the password must be 10 to 128 characters");
	}

	private static List<String> problemsWith(String password) {
		return FirstAdmin.problems("first.admin", password, "Ada Admin", "ada@example.com", "+905550000100");
	}
}

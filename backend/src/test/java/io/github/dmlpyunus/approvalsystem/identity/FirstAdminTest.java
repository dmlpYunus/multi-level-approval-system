package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

/** What the five values of the first admin must be, before anything is created. */
class FirstAdminTest {

	static final String PASSWORD = "the-first-password";

	static final String NUL_PROBLEM = "the password must not contain a NUL character";

	static final String PASSWORD_PROBLEM = "the password must have at least 10 characters and at most 72 bytes in UTF-8";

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
	void aPasswordHasAtLeastTenCharactersAndAtMostSeventyTwoBytes() {
		assertThat(UserRules.PASSWORD_MIN).isEqualTo(10);
		assertThat(UserRules.PASSWORD_MAX_BYTES).isEqualTo(72);

		// the rule of a password a person chooses: a short first password lets whoever knows it take the account
		// before its owner logs in, and BCrypt hashes no more than 72 bytes of a password
		assertThat(problemsWith("123456789")).containsExactly(PASSWORD_PROBLEM);
		assertThat(problemsWith("1234567890")).isEmpty();
		assertThat(problemsWith("p".repeat(72))).isEmpty();
		assertThat(problemsWith("p".repeat(73))).containsExactly(PASSWORD_PROBLEM);
		assertThat(problemsWith("p".repeat(129))).containsExactly(PASSWORD_PROBLEM);
	}

	@Test
	void aPasswordWithANulCharacterIsNoPassword() {
		// the login would refuse it, so whoever started with it could never log in; environment variables hold none, but
		// a setting from a file or a command line can
		assertThat(problemsWith("a-password\u0000of-my-own")).containsExactly(NUL_PROBLEM);
		assertThat(problemsWith("\u0000".repeat(12))).containsExactly(NUL_PROBLEM);
	}

	@Test
	void theLimitIsInBytesOfUtf8NotInCharacters() {
		assertThat(problemsWith("ş".repeat(10))).isEmpty();
		// 36 two-byte letters are 72 bytes, 37 are 74; 24 three-byte characters are 72 bytes, 25 are 75
		assertThat(problemsWith("ş".repeat(36))).isEmpty();
		assertThat(problemsWith("ş".repeat(37))).containsExactly(PASSWORD_PROBLEM);
		assertThat(problemsWith("€".repeat(24))).isEmpty();
		assertThat(problemsWith("€".repeat(25))).containsExactly(PASSWORD_PROBLEM);
	}

	@Test
	void everyProblemIsToldAtOnce() {
		assertThat(FirstAdmin.problems("", "short", "", "", "")).containsExactly("the username is missing",
				"the name is missing", "the e-mail address is missing", "the phone number is missing", PASSWORD_PROBLEM);
	}

	@Test
	void aNewUserIsCreatedAtTheClocksTime() throws Exception {
		Instant fixed = Instant.parse("2031-02-03T04:05:06Z");
		AppUserRepository users = mock(AppUserRepository.class);
		PasswordEncoder passwords = mock(PasswordEncoder.class);
		org.mockito.Mockito.when(passwords.encode(any())).thenReturn("{noop}hash");
		FirstAdmin firstAdmin = new FirstAdmin(users, passwords, mock(ApplicationEventPublisher.class),
				Clock.fixed(fixed, ZoneOffset.UTC), "first.admin", PASSWORD, "Ada Admin", "ada@example.com",
				"+905550000100");

		firstAdmin.run(null);

		ArgumentCaptor<AppUser> saved = ArgumentCaptor.forClass(AppUser.class);
		verify(users).save(saved.capture());
		assertThat(saved.getValue().memberSince()).isEqualTo(fixed);
	}

	private static List<String> problemsWith(String password) {
		return FirstAdmin.problems("first.admin", password, "Ada Admin", "ada@example.com", "+905550000100");
	}
}

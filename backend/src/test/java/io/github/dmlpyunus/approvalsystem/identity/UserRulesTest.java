package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

/** What a username, a name, an e-mail address and a phone number may look like. */
class UserRulesTest {

	static final String USERNAME = "first.admin";
	static final String NAME = "Ada Admin";
	static final String EMAIL = "ada@example.com";
	static final String PHONE = "+905550000100";

	@Test
	void validValuesHaveNoProblems() {
		assertThat(UserRules.problems(USERNAME, NAME, EMAIL, PHONE)).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "abc", "a1b", "first.admin", "ayse_sahin", "ayse-sahin", "0abc", "a.b",
			"abcdefghijklmnopqrstuvwxyz012345" })
	void usernamesAreThreeToThirtyTwoOfLettersDigitsAndThreeSeparators(String username) {
		assertThat(UserRules.problems(username, NAME, EMAIL, PHONE)).isEmpty();
		assertThat(username).matches(UserRules.USERNAME);
	}

	@ParameterizedTest
	@ValueSource(strings = { "ab", ".abc", "-abc", "_abc", "Abc", "ayşe", "ayse sahin", "ayse@sahin", "ayse/sahin",
			"abcdefghijklmnopqrstuvwxyz0123456" })
	void otherUsernamesAreProblems(String username) {
		assertThat(UserRules.problems(username, NAME, EMAIL, PHONE)).hasSize(1).first().asString().contains("username");
		assertThat(username).doesNotMatch(UserRules.USERNAME);
	}

	@ParameterizedTest
	@ValueSource(strings = { "+905550000100", "+12025550123", "+4930123456", "+12345678" })
	void aPhoneNumberIsInInternationalForm(String phone) {
		assertThat(UserRules.problems(USERNAME, NAME, EMAIL, phone)).isEmpty();
		assertThat(phone).matches(UserRules.PHONE);
	}

	@ParameterizedTest
	@ValueSource(strings = { "05551234567", "905551234567", "+0905551234567", "+90 555 123 45 67", "+90-555-1234567",
			"+9055512", "+9055512345678901", "+90555abc4567" })
	void otherPhoneNumbersAreProblems(String phone) {
		assertThat(UserRules.problems(USERNAME, NAME, EMAIL, phone)).hasSize(1).first().asString().contains("phone");
		assertThat(phone).doesNotMatch(UserRules.PHONE);
	}

	@Test
	void aNameHasAtMostEightyCharactersAndAnEmailAddressAtMostOneHundredAndTwenty() {
		assertThat(UserRules.NAME_MAX).isEqualTo(80);
		assertThat(UserRules.EMAIL_MAX).isEqualTo(120);

		assertThat(UserRules.problems(USERNAME, "n".repeat(80), EMAIL, PHONE)).isEmpty();
		assertThat(UserRules.problems(USERNAME, "n".repeat(81), EMAIL, PHONE)).hasSize(1).first().asString()
			.contains("name");
		String longest = "e".repeat(120 - "@example.com".length()) + "@example.com";
		assertThat(UserRules.problems(USERNAME, NAME, longest, PHONE)).isEmpty();
		assertThat(UserRules.problems(USERNAME, NAME, "e" + longest, PHONE)).hasSize(1).first().asString()
			.contains("e-mail");
	}

	@ParameterizedTest
	@ValueSource(strings = { "ada", "ada@", "@example.com", "ada@@example.com", "ada@exa mple.com", "ada example.com",
			" ada@example.com", "ada@example.com\n" })
	void anEmailAddressIsSomethingBeforeAndAfterOneAtSignAndNoSpace(String email) {
		assertThat(UserRules.problems(USERNAME, NAME, email, PHONE)).hasSize(1).first().asString().contains("e-mail");
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { " ", "\t" })
	void aValueThatIsMissingIsSaidSo(String missing) {
		assertThat(UserRules.problems(missing, NAME, EMAIL, PHONE)).containsExactly("the username is missing");
		assertThat(UserRules.problems(USERNAME, missing, EMAIL, PHONE)).containsExactly("the name is missing");
		assertThat(UserRules.problems(USERNAME, NAME, missing, PHONE)).containsExactly("the e-mail address is missing");
		assertThat(UserRules.problems(USERNAME, NAME, EMAIL, missing)).containsExactly("the phone number is missing");
	}

	@Test
	void everyProblemIsToldNotOnlyTheFirst() {
		List<String> problems = UserRules.problems("", "n".repeat(81), "ada", "0555");

		assertThat(problems).hasSize(4);
	}

	@Test
	void aPasswordFitsTheHashUpToSeventyTwoBytesOfUtf8() {
		assertThat(UserRules.PASSWORD_MIN).isEqualTo(10);
		assertThat(UserRules.PASSWORD_MAX_BYTES).isEqualTo(72);

		assertThat(UserRules.fitsTheHash("p".repeat(72))).isTrue();
		assertThat(UserRules.fitsTheHash("p".repeat(73))).isFalse();
		// bytes, not characters: 36 two-byte letters are 72 bytes and 37 are 74; 24 three-byte characters are 72 and 25
		// are 75; 18 characters of four bytes are 72 and 19 are 76
		assertThat(UserRules.fitsTheHash("ş".repeat(36))).isTrue();
		assertThat(UserRules.fitsTheHash("ş".repeat(37))).isFalse();
		assertThat(UserRules.fitsTheHash("€".repeat(24))).isTrue();
		assertThat(UserRules.fitsTheHash("€".repeat(25))).isFalse();
		assertThat(UserRules.fitsTheHash("😀".repeat(18))).isTrue();
		assertThat(UserRules.fitsTheHash("😀".repeat(19))).isFalse();
		// how long a password has to be is another rule
		assertThat(UserRules.fitsTheHash("")).isTrue();
	}

	@Test
	void aLongTextIsNotCountedByteByByte() {
		assertThat(UserRules.fitsTheHash("p".repeat(50_000_000))).isFalse();
	}

	@Test
	void aNulCharacterIsWhatTheNoNulPatternRefuses() {
		assertThat("a password").matches(UserRules.NO_NUL);
		assertThat("a pass\u0000word").doesNotMatch(UserRules.NO_NUL);
		assertThat("\u0000").doesNotMatch(UserRules.NO_NUL);
	}
}

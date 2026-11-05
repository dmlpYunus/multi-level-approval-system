package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.stream.IntStream;

/** The password that an admin hands to a person who is new, or whose password was reset. */
class OneTimePasswordTest {

	static final String FORMAT = "[abcdefghjkmnpqrstuvwxyz23456789]{4}(-[abcdefghjkmnpqrstuvwxyz23456789]{4}){3}";

	@Test
	void aPasswordIsSixteenCharactersInFourGroupsOfFourJoinedByHyphens() {
		for (int attempt = 0; attempt < 200; attempt++) {
			String password = OneTimePassword.generate();

			assertThat(password).matches(FORMAT).hasSize(19);
			assertThat(password.replace("-", "")).hasSize(16);
		}
	}

	@Test
	void theAlphabetLeavesOutWhatIsTakenForSomethingElse() {
		assertThat(OneTimePassword.ALPHABET).hasSize(31).doesNotContain("i", "l", "o", "0", "1");
	}

	@Test
	void everyCharacterOfTheAlphabetIsDrawn() {
		Set<Character> drawn = new HashSet<>();
		IntStream.range(0, 2_000).forEach(attempt -> OneTimePassword.generate().chars()
			.filter(character -> character != '-').forEach(character -> drawn.add((char) character)));

		assertThat(drawn).containsExactlyInAnyOrderElementsOf(
				OneTimePassword.ALPHABET.chars().mapToObj(character -> (char) character).toList());
	}

	@Test
	void everyPasswordIsAnother() {
		Set<String> passwords = new HashSet<>();
		IntStream.range(0, 2_000).forEach(attempt -> passwords.add(OneTimePassword.generate()));

		assertThat(passwords).hasSize(2_000);
	}

	@Test
	void aPasswordIsOneThatAPersonCouldHaveChosenAndALoginTakes() {
		String password = OneTimePassword.generate();

		assertThat(password.length()).isGreaterThanOrEqualTo(UserRules.PASSWORD_MIN);
		assertThat(UserRules.fitsTheHash(password)).isTrue();
		assertThat(UserRules.isWithoutNul(password)).isTrue();
	}
}

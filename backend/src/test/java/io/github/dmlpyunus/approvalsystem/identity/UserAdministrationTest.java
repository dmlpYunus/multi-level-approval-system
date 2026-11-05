package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

/**
 * When what the database refused is a username that is taken, with no application around it. The refusals are made by
 * hand, as Hibernate makes them of PostgreSQL's: a kind that the SQL state gives in any language, and the name of the
 * key, which Hibernate reads from PostgreSQL's English message and so lacks on a server that words it otherwise.
 */
class UserAdministrationTest {

	static DataIntegrityViolationException refused(ConstraintKind kind, String key) {
		return new DataIntegrityViolationException("could not execute statement", new ConstraintViolationException(
				"could not execute statement", new SQLException("duplicate key", "23505"), "insert into ...", kind, key));
	}

	@Test
	void theUniqueKeyOfTheUsernameIsAUsernameThatIsTaken() {
		assertThat(UserAdministration.isUsernameTaken(refused(ConstraintKind.UNIQUE, "app_user_username_key"))).isTrue();
	}

	@Test
	void aUniqueKeyWithNoNameIsTheUsernamesBecauseItIsTheOneACallerCollidesOn() {
		// the server worded the refusal in another language, so there is no name to read
		assertThat(UserAdministration.isUsernameTaken(refused(ConstraintKind.UNIQUE, null))).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "app_user_pkey", "user_code_pkey" })
	void aUniqueKeyThatIsNamedAndIsAnothersIsNotAUsernameThatIsTaken(String key) {
		assertThat(UserAdministration.isUsernameTaken(refused(ConstraintKind.UNIQUE, key))).isFalse();
	}

	@ParameterizedTest
	@EnumSource(value = ConstraintKind.class, names = "UNIQUE", mode = EnumSource.Mode.EXCLUDE)
	void aRefusalThatIsNoUniqueKeyIsNotAUsernameThatIsTaken(ConstraintKind kind) {
		assertThat(UserAdministration.isUsernameTaken(refused(kind, "app_user_username_key"))).isFalse();
		assertThat(UserAdministration.isUsernameTaken(refused(kind, null))).isFalse();
	}

	@Test
	void aRefusalWithNoViolationBehindItIsNotAUsernameThatIsTaken() {
		assertThat(UserAdministration.isUsernameTaken(new DataIntegrityViolationException("something else"))).isFalse();
		assertThat(UserAdministration.isUsernameTaken(
				new DataIntegrityViolationException("something else", new SQLException("no violation")))).isFalse();
	}
}

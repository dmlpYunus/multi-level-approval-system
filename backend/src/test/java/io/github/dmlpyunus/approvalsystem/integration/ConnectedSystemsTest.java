package io.github.dmlpyunus.approvalsystem.integration;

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
 * When what the database refused is a code that is taken, with no application around it. The refusals are made by hand,
 * as Hibernate makes them of PostgreSQL's: a kind that the SQL state gives in any language, and the name of the key,
 * which Hibernate reads from PostgreSQL's English message and so lacks on a server that words it otherwise.
 */
class ConnectedSystemsTest {

	static DataIntegrityViolationException refused(ConstraintKind kind, String key) {
		return new DataIntegrityViolationException("could not execute statement", new ConstraintViolationException(
				"could not execute statement", new SQLException("duplicate key", "23505"), "insert into ...", kind, key));
	}

	@Test
	void theUniqueKeyOfTheCodeIsACodeThatIsTaken() {
		assertThat(ConnectedSystems.isCodeTaken(refused(ConstraintKind.UNIQUE, "connected_system_code_key"))).isTrue();
	}

	@Test
	void aUniqueKeyWithNoNameIsTheCodesBecauseItIsTheOneACallerCollidesOn() {
		// the server worded the refusal in another language, so there is no name to read
		assertThat(ConnectedSystems.isCodeTaken(refused(ConstraintKind.UNIQUE, null))).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "connected_system_pkey", "connected_system_key_hash_key",
			"system_request_system_id_external_id_key" })
	void aUniqueKeyThatIsNamedAndIsAnothersIsNotACodeThatIsTaken(String key) {
		assertThat(ConnectedSystems.isCodeTaken(refused(ConstraintKind.UNIQUE, key))).isFalse();
	}

	@ParameterizedTest
	@EnumSource(value = ConstraintKind.class, names = "UNIQUE", mode = EnumSource.Mode.EXCLUDE)
	void aRefusalThatIsNoUniqueKeyIsNotACodeThatIsTaken(ConstraintKind kind) {
		assertThat(ConnectedSystems.isCodeTaken(refused(kind, "connected_system_code_key"))).isFalse();
		assertThat(ConnectedSystems.isCodeTaken(refused(kind, null))).isFalse();
	}

	@Test
	void aRefusalWithNoViolationBehindItIsNotACodeThatIsTaken() {
		assertThat(ConnectedSystems.isCodeTaken(new DataIntegrityViolationException("something else"))).isFalse();
		assertThat(ConnectedSystems.isCodeTaken(
				new DataIntegrityViolationException("something else", new SQLException("no violation")))).isFalse();
	}
}

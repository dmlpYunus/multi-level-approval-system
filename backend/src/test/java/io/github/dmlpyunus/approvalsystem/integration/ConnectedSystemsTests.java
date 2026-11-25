package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import io.github.dmlpyunus.approvalsystem.integration.ConnectedSystems.RegisteredSystem;
import io.github.dmlpyunus.approvalsystem.secrets.SecretCipher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.URI;
import java.util.List;
import java.util.UUID;

/**
 * Connected systems as the application keeps them. The database is shared with the other tests, so each test
 * registers systems of its own.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ConnectedSystemsTests {

	/** Where Hibernate logs a statement that the database refused. */
	static final String HIBERNATE_JDBC_ERRORS = "org.hibernate.orm.jdbc.error";

	@Autowired ConnectedSystems systems;
	@Autowired SystemAdministration administration;
	@Autowired DemoSystemSeeder seeder;
	@Autowired SecretCipher cipher;
	@Autowired JdbcTemplate jdbc;

	@Test
	void theKeyAndTheSecretAreReadableOnlyAtRegistration() {
		RegisteredSystem registered = systems.register("Test", "Test talebi", null, uniqueCode(), null);

		var row = jdbc.queryForMap("SELECT * FROM connected_system WHERE id = ?", registered.id());
		List<String> columns = row.values().stream().map(String::valueOf).toList();

		// Not even the random part of either, which is what a copy without the prefix would hold
		assertThat(columns).noneMatch(column -> column.contains(registered.key().substring(SystemKey.PREFIX.length())));
		assertThat(columns)
			.noneMatch(column -> column.contains(registered.webhookSecret().substring(WebhookSecret.PREFIX.length())));
		assertThat(row.get("key_hash")).isEqualTo(SystemKey.hash(registered.key()));
		assertThat((String) row.get("webhook_secret")).startsWith("v1:");
		// What the database holds is the secret that was handed out, sealed
		assertThat(cipher.decrypt((String) row.get("webhook_secret"))).isEqualTo(registered.webhookSecret());
		assertThat(systems.authenticate(registered.key())).get()
			.isEqualTo(new SystemPrincipal(registered.id(), registered.code()));
		// The registration may end up in a log line
		assertThat(registered.toString()).doesNotContain(registered.key(), registered.webhookSecret());
	}

	@Test
	void everySystemGetsAKeyAndASecretOfItsOwn() {
		RegisteredSystem first = systems.register("Test", "Test talebi", null, uniqueCode(), null);
		RegisteredSystem second = systems.register("Test", "Test talebi", null, uniqueCode(), null);

		assertThat(first.key()).isNotEqualTo(second.key());
		assertThat(first.webhookSecret()).isNotEqualTo(second.webhookSecret());
		assertThat(systems.authenticate(first.key())).get().extracting(SystemPrincipal::id).isEqualTo(first.id());
		assertThat(systems.authenticate(second.key())).get().extracting(SystemPrincipal::id).isEqualTo(second.id());
	}

	@Test
	void anythingButAKeyDoesNotAuthenticate() {
		assertThat(systems.authenticate("mlas_unknown")).isEmpty();
		assertThat(systems.authenticate("")).isEmpty();
		// A hash, which is what the database holds, is no key
		assertThat(systems.authenticate(SystemKey.hash(DemoSystems.ANNOUNCEMENTS_KEY))).isEmpty();
		// The prefix is part of the key
		assertThat(systems.authenticate(DemoSystems.ANNOUNCEMENTS_KEY.substring(SystemKey.PREFIX.length()))).isEmpty();
	}

	@Test
	void aCodeIsUniqueAndTradeOrderIsReserved() {
		String code = uniqueCode();
		systems.register("First", "Test talebi", null, code, null);

		assertThatThrownBy(() -> systems.register("Second", "Test talebi", null, code, null))
			.isInstanceOfSatisfying(SystemRefused.class,
					refused -> assertThat(refused.reason()).isEqualTo(SystemRefused.Reason.CODE_TAKEN))
			.hasMessage("This code is taken.");
		assertThatIllegalArgumentException()
			.isThrownBy(() -> systems.register("Third", "Test talebi", null, "trade-order", null))
			.withMessageContaining("trade-order");
	}

	@Test
	void registeringAnExistingIdIsRefused() {
		RegisteredSystem registered = systems.register("Test", "Test talebi", null, uniqueCode(), null);
		String code = uniqueCode();

		assertThatIllegalArgumentException()
			.isThrownBy(() -> systems.register(registered.id(), "Other", "Başka talep", null, code, null,
					"mlas_another_key"))
			.withMessageContaining(registered.id().toString());

		// the system stands as it was: the registration that was refused does not overwrite it, and its key opens it
		assertThat(jdbc.queryForMap("SELECT name, request_type_tr, code, key_hash FROM connected_system WHERE id = ?",
				registered.id()))
			.containsEntry("name", "Test")
			.containsEntry("request_type_tr", "Test talebi")
			.containsEntry("code", registered.code())
			.containsEntry("key_hash", SystemKey.hash(registered.key()));
		assertThat(systems.authenticate(registered.key())).isPresent();
		assertThat(systems.authenticate("mlas_another_key")).isEmpty();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM connected_system WHERE code = ?", Integer.class, code))
			.isZero();
	}

	/**
	 * The table has three unique keys: the id, the code and the hash of the key. Only a code that is taken is told as
	 * that. The hash of a key that is in use already is another thing, which cannot happen with the keys the gate makes
	 * and is a mistake of whoever gave one: it stays the database's refusal. Hibernate logs the statement the database
	 * refused with its whole message: this test leaves that out of the log of the run.
	 */
	@Test
	void aKeyThatIsInUseAlreadyIsNotToldAsACodeThatIsTaken() {
		String key = "mlas_in_use_" + UUID.randomUUID();
		systems.register(UUID.randomUUID(), "First", "Test talebi", null, uniqueCode(), null, key);
		String code = uniqueCode();
		LoggingSystem logging = LoggingSystem.get(getClass().getClassLoader());
		logging.setLogLevel(HIBERNATE_JDBC_ERRORS, LogLevel.OFF);
		try {
			assertThatThrownBy(
					() -> systems.register(UUID.randomUUID(), "Second", "Test talebi", null, code, null, key))
				.isInstanceOf(DataIntegrityViolationException.class);
		}
		finally {
			logging.setLogLevel(HIBERNATE_JDBC_ERRORS, null);
		}

		assertThat(jdbc.queryForObject("SELECT count(*) FROM connected_system WHERE code = ?", Integer.class, code))
			.isZero();
	}

	/**
	 * The registry tells a code that is taken from the other unique keys of the table by their names: the id's, the
	 * code's and the hash of the key's. A fourth one is a decision for it, and this is where that is found out.
	 */
	@Test
	void theTableHasTheUniqueKeysThatTheRegistryKnows() {
		assertThat(jdbc.queryForList("SELECT conname FROM pg_constraint WHERE conrelid = 'connected_system'::regclass "
				+ "AND contype IN ('p', 'u')", String.class))
			.containsExactlyInAnyOrder("connected_system_pkey", "connected_system_code_key",
					"connected_system_key_hash_key");
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "key_without_prefix", "MLAS_upper_case", "mlas", "Bearer mlas_key" })
	void aKeyWithoutThePrefixIsRefused(String key) {
		String code = uniqueCode();

		// the text is not repeated: it may be a secret that is kept in another form
		assertThatIllegalArgumentException()
			.isThrownBy(() -> systems.register(UUID.randomUUID(), "Test", "Test talebi", null, code, null, key))
			.withMessage("A system key starts with mlas_");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM connected_system WHERE code = ?", Integer.class, code))
			.isZero();
	}

	@Test
	void aClosedSystemNoLongerAuthenticates() {
		RegisteredSystem registered = systems.register("Test", "Test talebi", null, uniqueCode(), null);
		assertThat(systems.authenticate(registered.key())).isPresent();

		administration.close(DemoUsers.ADMIN, registered.id());

		assertThat(systems.authenticate(registered.key())).isEmpty();
		// Its code stays with it: no other system takes it over
		assertThatThrownBy(() -> systems.register("Another", "Test talebi", null, registered.code(), null))
			.isInstanceOf(SystemRefused.class);
	}

	@Test
	void theWebhookOfASystemIsItsAddressAndItsSecretClosedOrNot() {
		URI address = URI.create("https://shop.example.com/hooks/approval");
		RegisteredSystem registered = systems.register("Test", "Test talebi", null, uniqueCode(), address);

		assertThat(systems.webhookOf(registered.code())).get().satisfies(target -> {
			assertThat(target.url()).isEqualTo(address);
			// The secret the system was handed, opened again
			assertThat(target.secret()).isEqualTo(registered.webhookSecret());
			// The target may end up in a log line
			assertThat(target.toString()).doesNotContain(registered.webhookSecret());
		});

		// Its pending requests go on, and so do their outcomes
		administration.close(DemoUsers.ADMIN, registered.id());

		assertThat(systems.webhookOf(registered.code())).isPresent();
	}

	@Test
	void thereIsNoWebhookWithoutAnAddressOrASystem() {
		RegisteredSystem registered = systems.register("Test", "Test talebi", null, uniqueCode(), null);

		assertThat(systems.webhookOf(registered.code())).isEmpty();
		assertThat(systems.webhookOf("no-such-system")).isEmpty();
		assertThat(systems.webhookOf("trade-order")).isEmpty();
	}

	@Test
	void theDemoSystemsAreThere() {
		assertThat(systems.authenticate(DemoSystems.ANNOUNCEMENTS_KEY)).get()
			.isEqualTo(new SystemPrincipal(DemoSystems.ANNOUNCEMENTS, "announcement"));
		assertThat(systems.authenticate(DemoSystems.PRICE_CHANGES_KEY)).get()
			.isEqualTo(new SystemPrincipal(DemoSystems.PRICE_CHANGES, "price-change"));
		assertThat(jdbc.queryForMap("SELECT name, request_type_tr, request_type_en, webhook_url FROM connected_system "
				+ "WHERE id = ?",
				DemoSystems.ANNOUNCEMENTS))
			.containsEntry("name", "Duyuru sistemi")
			.containsEntry("request_type_tr", "Toplu duyuru")
			.containsEntry("request_type_en", "Mass announcement")
			.containsEntry("webhook_url", null);
		assertThat(jdbc.queryForMap("SELECT name, request_type_tr, request_type_en, webhook_url FROM connected_system "
				+ "WHERE id = ?",
				DemoSystems.PRICE_CHANGES))
			.containsEntry("name", "Online mağaza")
			.containsEntry("request_type_tr", "Fiyat değişikliği")
			.containsEntry("request_type_en", "Price change")
			.containsEntry("webhook_url", null);
	}

	@Test
	void requestTypesGiveBothNamesOfTheDemoSystems() {
		assertThat(systems.requestTypes())
			.extracting(RequestTypeView::type, RequestTypeView::nameTr, RequestTypeView::nameEn,
					RequestTypeView::system)
			.contains(tuple("announcement", "Toplu duyuru", "Mass announcement", "Duyuru sistemi"),
					tuple("price-change", "Fiyat değişikliği", "Price change", "Online mağaza"));
	}

	@Test
	void seedingAgainLeavesTheDemoSystemsAsTheyWere() {
		String sealed = jdbc.queryForObject("SELECT webhook_secret FROM connected_system WHERE id = ?", String.class,
				DemoSystems.PRICE_CHANGES);

		seeder.seed();

		assertThat(jdbc.queryForObject("SELECT webhook_secret FROM connected_system WHERE id = ?", String.class,
				DemoSystems.PRICE_CHANGES)).isEqualTo(sealed);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM connected_system WHERE id IN (?, ?)", Integer.class,
				DemoSystems.ANNOUNCEMENTS, DemoSystems.PRICE_CHANGES)).isEqualTo(2);
	}

	private static String uniqueCode() {
		return "test-" + UUID.randomUUID().toString().substring(0, 8);
	}
}

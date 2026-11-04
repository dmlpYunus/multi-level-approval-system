package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.integration.ConnectedSystems.RegisteredSystem;
import io.github.dmlpyunus.approvalsystem.secrets.SecretCipher;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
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

	@Autowired ConnectedSystems systems;
	@Autowired DemoSystemSeeder seeder;
	@Autowired SecretCipher cipher;
	@Autowired JdbcTemplate jdbc;

	@Test
	void theKeyAndTheSecretAreReadableOnlyAtRegistration() {
		RegisteredSystem registered = systems.register("Test", "Test talebi", uniqueCode(), null);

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
		RegisteredSystem first = systems.register("Test", "Test talebi", uniqueCode(), null);
		RegisteredSystem second = systems.register("Test", "Test talebi", uniqueCode(), null);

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
		systems.register("First", "Test talebi", code, null);

		assertThatIllegalArgumentException().isThrownBy(() -> systems.register("Second", "Test talebi", code, null))
			.withMessageContaining(code);
		assertThatIllegalArgumentException()
			.isThrownBy(() -> systems.register("Third", "Test talebi", "trade-order", null))
			.withMessageContaining("trade-order");
	}

	@Test
	void aClosedSystemNoLongerAuthenticates() {
		RegisteredSystem registered = systems.register("Test", "Test talebi", uniqueCode(), null);
		assertThat(systems.authenticate(registered.key())).isPresent();

		systems.close(registered.id());

		assertThat(systems.authenticate(registered.key())).isEmpty();
		// Its code stays with it: no other system takes it over
		assertThatIllegalArgumentException()
			.isThrownBy(() -> systems.register("Another", "Test talebi", registered.code(), null));
	}

	@Test
	void theWebhookOfASystemIsItsAddressAndItsSecretClosedOrNot() {
		URI address = URI.create("https://shop.example.com/hooks/approval");
		RegisteredSystem registered = systems.register("Test", "Test talebi", uniqueCode(), address);

		assertThat(systems.webhookOf(registered.code())).get().satisfies(target -> {
			assertThat(target.url()).isEqualTo(address);
			// The secret the system was handed, opened again
			assertThat(target.secret()).isEqualTo(registered.webhookSecret());
			// The target may end up in a log line
			assertThat(target.toString()).doesNotContain(registered.webhookSecret());
		});

		// Its pending requests go on, and so do their outcomes
		systems.close(registered.id());

		assertThat(systems.webhookOf(registered.code())).isPresent();
	}

	@Test
	void thereIsNoWebhookWithoutAnAddressOrASystem() {
		RegisteredSystem registered = systems.register("Test", "Test talebi", uniqueCode(), null);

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
		assertThat(jdbc.queryForMap("SELECT name, request_type, webhook_url FROM connected_system WHERE id = ?",
				DemoSystems.ANNOUNCEMENTS))
			.containsEntry("name", "Duyuru sistemi")
			.containsEntry("request_type", "Toplu duyuru")
			.containsEntry("webhook_url", null);
		assertThat(jdbc.queryForMap("SELECT name, request_type, webhook_url FROM connected_system WHERE id = ?",
				DemoSystems.PRICE_CHANGES))
			.containsEntry("name", "Online mağaza")
			.containsEntry("request_type", "Fiyat değişikliği")
			.containsEntry("webhook_url", null);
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

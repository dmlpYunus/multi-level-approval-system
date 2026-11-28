package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What a connected system may be called, and which address its webhooks may go to, when it is registered and when an
 * admin changes it: one rule for both.
 */
class ConnectedSystemTest {

	static final Instant NOW = Instant.parse("2026-11-04T10:00:00Z");

	ConnectedSystem register(String name, String requestTypeTr, String code, URI webhookUrl) {
		return register(name, requestTypeTr, null, code, webhookUrl);
	}

	ConnectedSystem register(String name, String requestTypeTr, String requestTypeEn, String code, URI webhookUrl) {
		return ConnectedSystem.register(UUID.randomUUID(), name, requestTypeTr, requestTypeEn, code, webhookUrl,
				SystemKey.hash("mlas_test"), "v1:sealed", NOW);
	}

	@Test
	void aRegisteredSystemIsActiveUntilItIsClosed() {
		URI webhook = URI.create("https://shop.example.com/hooks/approval");
		ConnectedSystem system = register("Online mağaza", "Fiyat değişikliği", "price-change", webhook);

		assertThat(system.active()).isTrue();
		assertThat(system.name()).isEqualTo("Online mağaza");
		assertThat(system.requestTypeTr()).isEqualTo("Fiyat değişikliği");
		assertThat(system.code()).isEqualTo("price-change");
		assertThat(system.webhookUrl()).isEqualTo(webhook);
		assertThat(system.createdAt()).isEqualTo(NOW);

		system.close();

		assertThat(system.active()).isFalse();
	}

	@Test
	void aWebhookAddressIsOptional() {
		assertThat(register("Duyuru sistemi", "Toplu duyuru", "announcement", null).webhookUrl()).isNull();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { " ", "\t" })
	void aBlankNameAndNoRequestTypeAtAllAreRefused(String text) {
		assertThatIllegalArgumentException().isThrownBy(() -> register(text, "Toplu duyuru", "announcement", null));
		assertThatIllegalArgumentException().isThrownBy(() -> register("Duyuru sistemi", text, "announcement", null));
	}

	@Test
	void registersWithOnlyATurkishOrOnlyAnEnglishRequestType() {
		ConnectedSystem turkishOnly = register("Duyuru sistemi", "Toplu duyuru", null, "announcement", null);
		ConnectedSystem englishOnly = register("Duyuru sistemi", null, "Mass announcement", "announcement", null);

		assertThat(turkishOnly.requestTypeTr()).isEqualTo("Toplu duyuru");
		assertThat(turkishOnly.requestTypeEn()).isNull();
		assertThat(englishOnly.requestTypeTr()).isNull();
		assertThat(englishOnly.requestTypeEn()).isEqualTo("Mass announcement");
	}

	@Test
	void refusesARegistrationWithNeitherRequestType() {
		String message = "Give the request type in Turkish, in English or both, each of at most 60 characters";

		assertThatIllegalArgumentException()
			.isThrownBy(() -> register("Duyuru sistemi", null, null, "announcement", null))
			.withMessage(message);
		assertThatIllegalArgumentException()
			.isThrownBy(() -> register("Duyuru sistemi", "", "   ", "announcement", null))
			.withMessage(message);
		assertThatIllegalArgumentException()
			.isThrownBy(() -> register("Duyuru sistemi", "ş".repeat(61), null, "announcement", null))
			.withMessage(message);
		assertThatIllegalArgumentException()
			.isThrownBy(() -> register("Duyuru sistemi", "Toplu duyuru", "e".repeat(61), "announcement", null))
			.withMessage(message);
	}

	@Test
	void aBlankRequestTypeIsStoredAsNotGiven() {
		ConnectedSystem system = register("Duyuru sistemi", "Toplu duyuru", "  ", "announcement", null);

		assertThat(system.requestTypeEn()).isNull();
		assertThat(system.requestTypeTr()).isEqualTo("Toplu duyuru");
	}

	@Test
	void aChangeListsBothRequestTypesInOrder() {
		ConnectedSystem system = register("Online mağaza", "Fiyat değişikliği", "Price change", "price-change", null);

		assertThat(system.change("Online mağaza", "Fiyat değişikliği", "Price update", null))
			.containsExactly(new Change("requestTypeEn", "Price change", "Price update"));
		assertThat(system.change("Online mağaza", "Fiyat güncellemesi", null, null)).containsExactly(
				new Change("requestTypeTr", "Fiyat değişikliği", "Fiyat güncellemesi"),
				new Change("requestTypeEn", "Price update", null));
		assertThat(system.requestTypeEn()).isNull();
		assertThatIllegalArgumentException().isThrownBy(() -> system.change("Online mağaza", " ", "", null));
		assertThat(system.requestTypeTr()).isEqualTo("Fiyat güncellemesi");
	}

	@Test
	void aNameAndARequestTypeHaveAtMostSixtyCharacters() {
		ConnectedSystem system = register("ç".repeat(60), "ş".repeat(60), "announcement", null);

		assertThat(system.name()).hasSize(60);
		assertThat(system.requestTypeTr()).hasSize(60);
		assertThatIllegalArgumentException()
			.isThrownBy(() -> register("ç".repeat(61), "Toplu duyuru", "announcement", null));
		assertThatIllegalArgumentException()
			.isThrownBy(() -> register("Duyuru sistemi", "ş".repeat(61), "announcement", null));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "a", "1abc", "-abc", "Abc", "abC", "ab_c", "ab c", "abç", "ab.c" })
	void aCodeStartsWithALetterAndHasLowercaseLettersDigitsAndHyphensOnly(String code) {
		assertThatIllegalArgumentException().isThrownBy(() -> register("Sistem", "Talep", code, null));
	}

	@ParameterizedTest
	@ValueSource(strings = { "ab", "announcement", "price-change", "a1", "a-", "x9-y-8" })
	void aCodeOfTwoToFortyCharactersIsAccepted(String code) {
		assertThat(register("Sistem", "Talep", code, null).code()).isEqualTo(code);
	}

	@Test
	void aCodeHasAtMostFortyCharacters() {
		assertThat(register("Sistem", "Talep", "a".repeat(40), null).code()).hasSize(40);
		assertThatIllegalArgumentException().isThrownBy(() -> register("Sistem", "Talep", "a".repeat(41), null));
	}

	@Test
	void theCodeOfTheTradingDemoIsReserved() {
		assertThatIllegalArgumentException().isThrownBy(() -> register("Sistem", "Talep", "trade-order", null))
			.withMessageContaining("trade-order");
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://localhost:8080/hook", "https://example.com/hooks/approval?source=gate",
			"HTTPS://EXAMPLE.COM/" })
	void aWebhookAddressIsAbsoluteHttpOrHttps(String address) {
		assertThat(register("Sistem", "Talep", "announcement", URI.create(address)).webhookUrl())
			.isEqualTo(URI.create(address));

		ConnectedSystem system = register("Sistem", "Talep", "announcement", null);
		system.change("Sistem", "Talep", null, URI.create(address));

		assertThat(system.webhookUrl()).isEqualTo(URI.create(address));
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://localhost:8080/hook", "http://127.0.0.1/hook", "http://10.1.2.3:9000/approval",
			"https://[::1]:8443/hook", "http://orders.internal/approval" })
	void aWebhookAddressMayBeInternal(String address) {
		// a host is all that is asked of the address, not that it can be reached from outside
		assertThat(register("Sistem", "Talep", "announcement", URI.create(address)).webhookUrl())
			.isEqualTo(URI.create(address));
	}

	@ParameterizedTest
	@ValueSource(strings = { "/hooks/approval", "example.com/hooks", "//example.com/hook", "ftp://example.com/hook",
			"mailto:ops@example.com", "file:///etc/hosts", "http:foo", "https:///hooks", "http:/hooks" })
	void anyOtherWebhookAddressIsRefused(String address) {
		assertThatIllegalArgumentException()
			.isThrownBy(() -> register("Sistem", "Talep", "announcement", URI.create(address)));

		URI webhook = URI.create("https://shop.example.com/hooks/approval");
		ConnectedSystem system = register("Sistem", "Talep", "announcement", webhook);
		assertThatIllegalArgumentException().isThrownBy(() -> system.change("Sistem", "Talep", null, URI.create(address)));
		assertThat(system.webhookUrl()).isEqualTo(webhook);
	}

	/**
	 * A user name or a password in the address is refused: the HTTP client sends none of it, so a receiver that asks
	 * for them would never get them, and the address is shown to every admin and kept in the audit trail for good. An
	 * empty user, before an {@code @} with nothing in front of it, is a user too.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "https://svc:S3cret@hooks.example.com/x", "http://hook@shop.example.com/hook",
			"http://hook:@shop.example.com/hook", "http://:s3cret@shop.example.com/hook", "http://@shop.example.com/hook",
			"https://hook%40team:s3cret@shop.example.com:8443/hook", "http://user:pass@10.1.2.3:9000/approval",
			"https://user:pass@[::1]:8443/hook" })
	void aWebhookAddressHasNoUserNameOrPassword(String address) {
		assertThatIllegalArgumentException()
			.isThrownBy(() -> register("Sistem", "Talep", "announcement", URI.create(address)))
			.withMessage("The webhook address must have no user name or password");

		URI webhook = URI.create("https://shop.example.com/hooks/approval");
		ConnectedSystem system = register("Sistem", "Talep", "announcement", webhook);
		assertThatIllegalArgumentException().isThrownBy(() -> system.change("Sistem", "Talep", null, URI.create(address)))
			.withMessage("The webhook address must have no user name or password");
		assertThat(system.webhookUrl()).isEqualTo(webhook);
	}

	// Changing

	@Test
	void aSystemChangesItsNameItsTypeAndItsAddressNotItsCode() {
		ConnectedSystem system = register("Online mağaza", "Fiyat değişikliği", "price-change", null);
		UUID id = system.id();

		List<Change> changes = system.change("Mağaza", "Fiyat güncellemesi", null,
				URI.create("https://shop.example.com/hooks/approval"));

		assertThat(changes).containsExactly(new Change("name", "Online mağaza", "Mağaza"),
				new Change("requestTypeTr", "Fiyat değişikliği", "Fiyat güncellemesi"),
				new Change("webhookUrl", null, "https://shop.example.com/hooks/approval"));
		assertThat(system.name()).isEqualTo("Mağaza");
		assertThat(system.requestTypeTr()).isEqualTo("Fiyat güncellemesi");
		assertThat(system.webhookUrl()).isEqualTo(URI.create("https://shop.example.com/hooks/approval"));
		// what an admin does not change
		assertThat(system.id()).isEqualTo(id);
		assertThat(system.code()).isEqualTo("price-change");
		assertThat(system.createdAt()).isEqualTo(NOW);
		assertThat(system.active()).isTrue();
		assertThat(system.sealedSecret()).isEqualTo("v1:sealed");
	}

	@Test
	void onlyWhatChangedIsSaid() {
		URI webhook = URI.create("https://shop.example.com/hooks/approval");
		ConnectedSystem system = register("Online mağaza", "Fiyat değişikliği", "price-change", webhook);

		assertThat(system.change("Online mağaza", "Fiyat değişikliği", null, webhook)).isEmpty();
		assertThat(system.change("Online mağaza", "Toplu duyuru", null, webhook))
			.containsExactly(new Change("requestTypeTr", "Fiyat değişikliği", "Toplu duyuru"));
		// an address that is taken away is a value that was there and now is not
		assertThat(system.change("Online mağaza", "Toplu duyuru", null, null))
			.containsExactly(new Change("webhookUrl", "https://shop.example.com/hooks/approval", null));
		assertThat(system.webhookUrl()).isNull();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { " ", "\t" })
	void aChangeIsRefusedWithABlankNameOrNoRequestTypeAtAll(String text) {
		ConnectedSystem system = register("Duyuru sistemi", "Toplu duyuru", "announcement", null);

		assertThatIllegalArgumentException().isThrownBy(() -> system.change(text, "Toplu duyuru", null, null));
		assertThatIllegalArgumentException().isThrownBy(() -> system.change("Duyuru sistemi", text, null, null));
		assertThat(system.name()).isEqualTo("Duyuru sistemi");
		assertThat(system.requestTypeTr()).isEqualTo("Toplu duyuru");
	}

	@Test
	void aChangeKeepsTheLimitsOfARegistration() {
		ConnectedSystem system = register("Duyuru sistemi", "Toplu duyuru", "announcement", null);

		system.change("ç".repeat(60), "ş".repeat(60), null, null);
		assertThat(system.name()).hasSize(60);
		assertThat(system.requestTypeTr()).hasSize(60);
		assertThatIllegalArgumentException().isThrownBy(() -> system.change("ç".repeat(61), "Toplu duyuru", null, null));
		assertThatIllegalArgumentException()
			.isThrownBy(() -> system.change("Duyuru sistemi", "ş".repeat(61), null, null));
		// a change refused changes nothing, not even what was fine in it
		assertThat(system.name()).isEqualTo("ç".repeat(60));
	}

	// Renewing the key, closing and opening

	@Test
	void renewingTheKeyReplacesTheHashAndTheSecretAndNothingElse() {
		URI webhook = URI.create("https://shop.example.com/hooks/approval");
		ConnectedSystem system = register("Online mağaza", "Fiyat değişikliği", "price-change", webhook);
		system.close();

		system.renewKey(SystemKey.hash("mlas_renewed"), "v1:renewed");

		assertThat(system.keyHash()).isEqualTo(SystemKey.hash("mlas_renewed"));
		assertThat(system.sealedSecret()).isEqualTo("v1:renewed");
		assertThat(system.name()).isEqualTo("Online mağaza");
		assertThat(system.code()).isEqualTo("price-change");
		assertThat(system.webhookUrl()).isEqualTo(webhook);
		// a key renewed does not open a closed system
		assertThat(system.active()).isFalse();
	}

	@Test
	void aClosedSystemOpensAgainWithTheCodeAndTheKeyItHad() {
		ConnectedSystem system = register("Duyuru sistemi", "Toplu duyuru", "announcement", null);
		String keyHash = system.keyHash();
		system.close();

		system.reopen();

		assertThat(system.active()).isTrue();
		assertThat(system.code()).isEqualTo("announcement");
		assertThat(system.keyHash()).isEqualTo(keyHash);
	}
}

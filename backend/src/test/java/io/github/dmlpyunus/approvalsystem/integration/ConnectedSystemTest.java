package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

/** What a connected system may be called, and which address its webhooks may go to. */
class ConnectedSystemTest {

	static final Instant NOW = Instant.parse("2026-11-04T10:00:00Z");

	ConnectedSystem register(String name, String requestType, String code, URI webhookUrl) {
		return ConnectedSystem.register(UUID.randomUUID(), name, requestType, code, webhookUrl,
				SystemKey.hash("mlas_test"), "v1:sealed", NOW);
	}

	@Test
	void aRegisteredSystemIsActiveUntilItIsClosed() {
		URI webhook = URI.create("https://shop.example.com/hooks/approval");
		ConnectedSystem system = register("Online mağaza", "Fiyat değişikliği", "price-change", webhook);

		assertThat(system.active()).isTrue();
		assertThat(system.name()).isEqualTo("Online mağaza");
		assertThat(system.requestType()).isEqualTo("Fiyat değişikliği");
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
	void aNameAndARequestTypeAreNotBlank(String text) {
		assertThatIllegalArgumentException().isThrownBy(() -> register(text, "Toplu duyuru", "announcement", null));
		assertThatIllegalArgumentException().isThrownBy(() -> register("Duyuru sistemi", text, "announcement", null));
	}

	@Test
	void aNameAndARequestTypeHaveAtMostSixtyCharacters() {
		ConnectedSystem system = register("ç".repeat(60), "ş".repeat(60), "announcement", null);

		assertThat(system.name()).hasSize(60);
		assertThat(system.requestType()).hasSize(60);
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
	}

	@ParameterizedTest
	@ValueSource(strings = { "/hooks/approval", "example.com/hooks", "//example.com/hook", "ftp://example.com/hook",
			"mailto:ops@example.com", "file:///etc/hosts", "http:foo", "https:///hooks", "http:/hooks" })
	void anyOtherWebhookAddressIsRefused(String address) {
		assertThatIllegalArgumentException()
			.isThrownBy(() -> register("Sistem", "Talep", "announcement", URI.create(address)));
	}
}

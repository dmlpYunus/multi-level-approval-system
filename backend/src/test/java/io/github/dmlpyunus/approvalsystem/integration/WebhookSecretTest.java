package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

import java.util.Base64;

/** What a webhook signing secret is made of, and the key that signs with it. */
class WebhookSecretTest {

	@Test
	void aSecretIsThePrefixAnd256RandomBitsInBase64() {
		String secret = WebhookSecret.generate();

		assertThat(secret).startsWith("whsec_");
		assertThat(Base64.getDecoder().decode(secret.substring("whsec_".length()))).hasSize(32);
		assertThat(WebhookSecret.generate()).isNotEqualTo(secret);
	}

	@Test
	void theKeyIsTheDecodedBytesAfterThePrefix() {
		assertThat(WebhookSecret.keyOf("whsec_AAECAw==")).containsExactly(0, 1, 2, 3);
		assertThat(WebhookSecret.keyOf(WebhookSecret.generate())).hasSize(32);
	}

	@Test
	void aTextWithoutThePrefixHasNoKey() {
		assertThatIllegalArgumentException().isThrownBy(() -> WebhookSecret.keyOf("AAECAw=="))
			.withMessageNotContaining("AAECAw");
	}
}

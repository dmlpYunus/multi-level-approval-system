package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The signature a webhook carries: the Standard Webhooks scheme, so that a receiver can verify it with a library. */
class WebhookSignatureTest {

	static final String SECRET = "whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw";

	@Test
	void matchesTheStandardWebhooksExample() {
		assertThat(WebhookSignature.sign(SECRET, "msg_p5jXN8AQM9LWM0D4loKWxJek", 1614265330, "{\"test\": 2432232314}"))
			.isEqualTo("v1,g0hM9SsE+OTPJTGt/tmIKtSyZlE3uFJELVlNIOLJ1OE=");
	}

	@Test
	void theBodyIsSignedAsUtf8() {
		// key=31f290f6bf06298aab4f08d43c3f082cf648a362da2da4b0 (the secret after whsec_, decoded, in hex)
		// printf '%s' 'msg_p5jXN8AQM9LWM0D4loKWxJek.1614265330.{"başlık":"Kulaklık indirimi"}' \
		//   | openssl dgst -sha256 -mac HMAC -macopt hexkey:$key -binary | base64
		assertThat(WebhookSignature.sign(SECRET, "msg_p5jXN8AQM9LWM0D4loKWxJek", 1614265330,
				"{\"başlık\":\"Kulaklık indirimi\"}"))
			.isEqualTo("v1,nywPGHm7CU1UyXNSpWyqDuAjXpeP1CSiFg70ChfsyKU=");
	}

	@Test
	void everyPartOfTheMessageAndTheSecretChangeTheSignature() {
		String signature = WebhookSignature.sign(SECRET, "msg_1", 1614265330, "{}");

		assertThat(WebhookSignature.sign(SECRET, "msg_1", 1614265330, "{}")).isEqualTo(signature);
		assertThat(WebhookSignature.sign(SECRET, "msg_2", 1614265330, "{}")).isNotEqualTo(signature);
		assertThat(WebhookSignature.sign(SECRET, "msg_1", 1614265331, "{}")).isNotEqualTo(signature);
		assertThat(WebhookSignature.sign(SECRET, "msg_1", 1614265330, "{ }")).isNotEqualTo(signature);
		assertThat(WebhookSignature.sign(WebhookSecret.generate(), "msg_1", 1614265330, "{}"))
			.isNotEqualTo(signature);
	}
}

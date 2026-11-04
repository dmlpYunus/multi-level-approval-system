package io.github.dmlpyunus.approvalsystem.integration;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;

/**
 * The signature of a webhook, made as the Standard Webhooks scheme has it, so that a receiver can verify it with the
 * library of its language: {@code v1,} and the Base64 of the HMAC-SHA256 of {@code id.timestamp.body}, under the key
 * of the system's secret, see {@link WebhookSecret#keyOf(String)}. The receiver gets the three parts in the headers
 * {@code webhook-id}, {@code webhook-timestamp} and {@code webhook-signature}.
 */
final class WebhookSignature {

	private static final String ALGORITHM = "HmacSHA256";

	private WebhookSignature() {
	}

	/**
	 * Signs a message.
	 *
	 * @param messageId what the message is called, the same on every attempt to deliver it
	 * @param timestamp the Unix time in seconds of this attempt
	 * @param body the text sent, as it is sent
	 */
	static String sign(String secret, String messageId, long timestamp, String body) {
		try {
			Mac mac = Mac.getInstance(ALGORITHM);
			mac.init(new SecretKeySpec(WebhookSecret.keyOf(secret), ALGORITHM));
			byte[] signature = mac.doFinal((messageId + "." + timestamp + "." + body).getBytes(StandardCharsets.UTF_8));
			return "v1," + Base64.getEncoder().encodeToString(signature);
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException("A webhook could not be signed", e);
		}
	}
}

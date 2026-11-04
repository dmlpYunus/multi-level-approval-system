package io.github.dmlpyunus.approvalsystem.integration;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * The secret a connected system's webhooks are signed with: {@value #PREFIX} and 256 random bits in Base64. The system
 * keeps the whole text; the signature is made with the 32 bytes after the prefix, see {@link #keyOf(String)}.
 */
final class WebhookSecret {

	static final String PREFIX = "whsec_";

	private static final int RANDOM_BYTES = 32;

	private static final SecureRandom RANDOM = new SecureRandom();

	private WebhookSecret() {
	}

	/** A new secret: the prefix and the standard Base64 of 32 random bytes. */
	static String generate() {
		byte[] bytes = new byte[RANDOM_BYTES];
		RANDOM.nextBytes(bytes);
		return PREFIX + Base64.getEncoder().encodeToString(bytes);
	}

	/** The key bytes of a secret: its Base64 after the prefix, decoded. */
	static byte[] keyOf(String secret) {
		if (!secret.startsWith(PREFIX)) {
			// The text is not repeated: it may be a secret kept in another form
			throw new IllegalArgumentException("A webhook secret starts with " + PREFIX);
		}
		return Base64.getDecoder().decode(secret.substring(PREFIX.length()));
	}
}

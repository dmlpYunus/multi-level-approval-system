package io.github.dmlpyunus.approvalsystem.integration;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * The key a connected system sends as {@code Authorization: Bearer <key>}: {@value #PREFIX} and 256 random bits.
 * The database keeps only {@link #hash(String) its hash}, so a key can be shown once, when it is made.
 */
final class SystemKey {

	static final String PREFIX = "mlas_";

	private static final int RANDOM_BYTES = 32;

	private static final SecureRandom RANDOM = new SecureRandom();

	private SystemKey() {
	}

	/** A new key: the prefix and 32 random bytes in URL-safe Base64 without padding, 48 characters in all. */
	static String generate() {
		byte[] bytes = new byte[RANDOM_BYTES];
		RANDOM.nextBytes(bytes);
		return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	/** The SHA-256 of the key, in lower-case hex. */
	static String hash(String key) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("Every Java runtime has SHA-256", e);
		}
	}
}

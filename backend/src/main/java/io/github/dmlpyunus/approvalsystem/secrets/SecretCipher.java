package io.github.dmlpyunus.approvalsystem.secrets;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * Seals the secrets the application must read back, and opens them again. A sealed value is AES-256 in GCM mode,
 * which also detects a change: a value that was altered, or sealed under another key, is refused, never read as
 * something else.
 * <p>
 * A sealed value reads {@code v1:} and then the Base64 of the IV, the ciphertext and the tag, in that order. The IV
 * is 12 bytes, new for every value, so the same secret seals differently each time; the tag is 16 bytes. A later
 * layout would take a prefix of its own, and values sealed before would still open.
 */
@Component
public class SecretCipher {

	/** What application.yml falls back to without ENCRYPTION_KEY, for local runs. */
	static final String DEVELOPMENT_KEY = "bG9jYWwtZGV2ZWxvcG1lbnQta2V5LWNoYW5nZS1tZSE=";

	private static final String VERSION = "v1:";

	private static final String TRANSFORMATION = "AES/GCM/NoPadding";

	private static final int KEY_BYTES = 32;

	private static final int IV_BYTES = 12;

	private static final int TAG_BITS = 128;

	private static final int TAG_BYTES = TAG_BITS / Byte.SIZE;

	private final SecretKey key;

	private final SecureRandom random = new SecureRandom();

	public SecretCipher(@Value("${app.security.encryption-key}") String base64Key,
			@Value("${app.demo.enabled}") boolean demo) {
		this.key = keyFrom(base64Key, demo);
	}

	/**
	 * The key that seals and opens secrets. The development key in application.yml is public, so anyone could open
	 * what is sealed under it: it is accepted only beside the demo data, whose users and passwords are public too.
	 * A refusal never repeats the key.
	 */
	private static SecretKey keyFrom(String base64Key, boolean demo) {
		byte[] bytes;
		try {
			bytes = Base64.getDecoder().decode(base64Key);
		}
		catch (IllegalArgumentException e) {
			// Not chained: the decoder's message quotes a character of the key
			throw new IllegalStateException("app.security.encryption-key is not valid Base64; "
					+ "set ENCRYPTION_KEY to 32 random bytes in Base64 (openssl rand -base64 32)");
		}
		if (bytes.length != KEY_BYTES) {
			throw new IllegalStateException("app.security.encryption-key must be 32 bytes in Base64; "
					+ "set ENCRYPTION_KEY to one (openssl rand -base64 32)");
		}
		if (Arrays.equals(bytes, Base64.getDecoder().decode(DEVELOPMENT_KEY)) && !demo) {
			throw new IllegalStateException("app.security.encryption-key is the public development key; "
					+ "set ENCRYPTION_KEY to a key of your own when the demo data is off");
		}
		return new SecretKeySpec(bytes, "AES");
	}

	/** Seals a secret for the database. */
	public String encrypt(String plain) {
		byte[] iv = new byte[IV_BYTES];
		random.nextBytes(iv);
		try {
			Cipher cipher = Cipher.getInstance(TRANSFORMATION);
			cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
			// The ciphertext, with the tag after it
			byte[] ciphertext = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
			byte[] value = ByteBuffer.allocate(IV_BYTES + ciphertext.length).put(iv).put(ciphertext).array();
			return VERSION + Base64.getEncoder().encodeToString(value);
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException("A secret could not be sealed", e);
		}
	}

	/**
	 * Opens a value that {@link #encrypt} sealed.
	 *
	 * @throws IllegalStateException when the value is not in the form {@code encrypt} writes, was changed, or was
	 * sealed under another key. The message never repeats the value, which may be a secret kept before encryption.
	 */
	public String decrypt(String sealed) {
		if (!sealed.startsWith(VERSION)) {
			throw new IllegalStateException("A stored secret does not start with " + VERSION
					+ ", so this application did not seal it");
		}
		byte[] value;
		try {
			value = Base64.getDecoder().decode(sealed.substring(VERSION.length()));
		}
		catch (IllegalArgumentException e) {
			// Not chained: the decoder's message quotes a character of the value
			throw new IllegalStateException("A stored secret is not valid Base64");
		}
		if (value.length < IV_BYTES + TAG_BYTES) {
			throw new IllegalStateException("A stored secret is too short to hold an IV and a tag");
		}
		try {
			Cipher cipher = Cipher.getInstance(TRANSFORMATION);
			cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, value, 0, IV_BYTES));
			byte[] plain = cipher.doFinal(value, IV_BYTES, value.length - IV_BYTES);
			return new String(plain, StandardCharsets.UTF_8);
		}
		catch (GeneralSecurityException e) {
			throw new IllegalStateException(
					"A stored secret could not be opened: it was changed, or sealed under another ENCRYPTION_KEY", e);
		}
	}
}

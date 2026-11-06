package io.github.dmlpyunus.approvalsystem.identity;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * The time-based one-time codes of RFC 6238, worked out with the JDK: HMAC-SHA1, six digits, steps of 30 seconds from
 * the Unix epoch. These are the settings authenticator apps assume when they are given only a secret.
 */
final class Totp {

	static final Duration STEP = Duration.ofSeconds(30);

	/** How many digits a code has. */
	static final int DIGITS = 6;

	private static final int MODULUS = 1_000_000;

	private Totp() {
	}

	/** The step an instant falls in: its Unix seconds divided by 30, rounded down. */
	static long stepAt(Instant at) {
		return Math.floorDiv(at.getEpochSecond(), STEP.toSeconds());
	}

	/** The instant a step ends, which is when the next one begins. */
	static Instant endOf(long step) {
		return Instant.ofEpochSecond((step + 1) * STEP.toSeconds());
	}

	/** The code of a step: {@value #DIGITS} digits, with the leading zeros kept. */
	static String code(byte[] secret, long step) {
		byte[] hash = hmacSha1(secret, ByteBuffer.allocate(Long.BYTES).putLong(step).array());
		// dynamic truncation, RFC 4226 section 5.3: four bytes from where the last nibble points, without the top bit
		int offset = hash[hash.length - 1] & 0x0F;
		int binary = ((hash[offset] & 0x7F) << 24) | ((hash[offset + 1] & 0xFF) << 16)
				| ((hash[offset + 2] & 0xFF) << 8) | (hash[offset + 3] & 0xFF);
		String digits = Integer.toString(binary % MODULUS);
		return "0".repeat(DIGITS - digits.length()) + digits;
	}

	/**
	 * The code a person typed, or empty when what they typed is none: {@value #DIGITS} ASCII digits, with any whitespace
	 * around them or between them left out. "482 913", as the demo shows a code and as authenticator apps group it,
	 * " 482913 " and "482913" are the same code. Digits of other scripts, and anything else, are not a code.
	 */
	static Optional<String> typedCode(String typed) {
		if (typed == null) {
			return Optional.empty();
		}
		StringBuilder digits = new StringBuilder(DIGITS);
		for (int i = 0; i < typed.length(); i++) {
			char character = typed.charAt(i);
			// isSpaceChar too: Character.isWhitespace leaves out the no-break spaces that some apps put between groups
			if (Character.isWhitespace(character) || Character.isSpaceChar(character)) {
				continue;
			}
			// the first character that cannot belong to a code ends the reading: only a run of whitespace is read to
			// its end
			if (character < '0' || character > '9' || digits.length() == DIGITS) {
				return Optional.empty();
			}
			digits.append(character);
		}
		return digits.length() == DIGITS ? Optional.of(digits.toString()) : Optional.empty();
	}

	/**
	 * The link that authenticator apps take a secret from, as a QR code or when it is opened on the phone itself: the
	 * Key URI Format of Google Authenticator, which names the issuer and the account and states the settings the codes
	 * are worked out with, so that an app need not assume them.
	 *
	 * @param key the secret in Base32, without spaces
	 */
	static String setupLink(String issuer, String account, String key) {
		return "otpauth://totp/" + encoded(issuer) + ":" + encoded(account) + "?secret=" + key + "&issuer="
				+ encoded(issuer) + "&algorithm=SHA1&digits=" + DIGITS + "&period=" + STEP.toSeconds();
	}

	/** Percent-encoded, a space as %20: the plus sign that a form uses for it means a plus sign in a link. */
	private static String encoded(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
	}

	private static byte[] hmacSha1(byte[] secret, byte[] message) {
		try {
			Mac mac = Mac.getInstance("HmacSHA1");
			mac.init(new SecretKeySpec(secret, "HmacSHA1"));
			return mac.doFinal(message);
		}
		catch (GeneralSecurityException e) {
			// Not chained: the cause of a bad key may quote it
			throw new IllegalStateException("A one-time code could not be worked out");
		}
	}
}

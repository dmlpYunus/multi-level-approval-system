package io.github.dmlpyunus.approvalsystem.secrets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Base64;
import java.util.HexFormat;

/** Secrets sealed for the database come back as they were, and only for the key that sealed them. */
class SecretCipherTest {

	static final String SECRET = "whsec_çğüş";

	SecretCipher cipher = new SecretCipher(SecretCipher.DEVELOPMENT_KEY, true);

	/** A key of that many bytes, written the way ENCRYPTION_KEY carries it. */
	static String keyOf(int bytes) {
		return Base64.getEncoder().encodeToString(new byte[bytes]);
	}

	/** The value with the character at that position swapped for another one of the Base64 alphabet. */
	static String changedAt(String sealed, int at) {
		char other = sealed.charAt(at) == 'A' ? 'B' : 'A';
		return sealed.substring(0, at) + other + sealed.substring(at + 1);
	}

	@Test
	void aSecretComesBackAsItWas() {
		String sealed = cipher.encrypt(SECRET);

		assertThat(sealed).startsWith("v1:").doesNotContain("whsec");
		assertThat(cipher.decrypt(sealed)).isEqualTo(SECRET);
	}

	@Test
	void anEmptySecretComesBackToo() {
		assertThat(cipher.decrypt(cipher.encrypt(""))).isEmpty();
	}

	@Test
	void theSameSecretSealsDifferentlyEachTime() {
		assertThat(cipher.encrypt(SECRET)).isNotEqualTo(cipher.encrypt(SECRET));
	}

	@Test
	void aChangedValueIsRefused() {
		String sealed = cipher.encrypt(SECRET);

		// One character of the IV, of the ciphertext and of the tag
		for (int at : new int[] {"v1:".length(), 20, sealed.length() - 1}) {
			String changed = changedAt(sealed, at);

			assertThatIllegalStateException().isThrownBy(() -> cipher.decrypt(changed))
				.withMessageNotContaining("whsec");
		}
	}

	@Test
	void anotherKeyCannotOpenIt() {
		String sealed = cipher.encrypt(SECRET);
		SecretCipher another = new SecretCipher(keyOf(32), false);

		assertThat(another.decrypt(another.encrypt(SECRET))).isEqualTo(SECRET);
		assertThatIllegalStateException().isThrownBy(() -> another.decrypt(sealed))
			.withMessageNotContaining("whsec");
	}

	@Test
	void aValueWithoutTheVersionIsRefused() {
		String unversioned = cipher.encrypt(SECRET).substring("v1:".length());

		assertThatIllegalStateException().isThrownBy(() -> cipher.decrypt(unversioned));
		assertThatIllegalStateException().isThrownBy(() -> cipher.decrypt("v2:" + unversioned));
		// A secret stored before encryption existed is not repeated in the message
		assertThatIllegalStateException().isThrownBy(() -> cipher.decrypt(SECRET))
			.withMessageNotContaining("whsec");
	}

	@Test
	void aValueThatIsNotBase64IsRefused() {
		assertThatIllegalStateException().isThrownBy(() -> cipher.decrypt("v1:not Base64!"));
	}

	@ParameterizedTest(name = "{0} bytes")
	@ValueSource(ints = {0, 11, 27})
	void aValueTooShortForAnIvAndATagIsRefused(int length) {
		String sealed = "v1:" + Base64.getEncoder().encodeToString(new byte[length]);

		assertThatIllegalStateException().isThrownBy(() -> cipher.decrypt(sealed));
	}

	/**
	 * Test case 14 of the GCM specification (McGrew and Viega), AES-256 with a zero key and a zero IV, written the way
	 * a value is kept: a value sealed today must open after any later change.
	 */
	@Test
	void aValueBuiltFromAPublishedTestVectorOpens() {
		String iv = "000000000000000000000000";
		String ciphertext = "cea7403d4d606b6e074ec5d3baf39d18";
		String tag = "d0d1c8a799996bf0265b98b5d48ab919";
		String sealed = "v1:" + Base64.getEncoder().encodeToString(HexFormat.of().parseHex(iv + ciphertext + tag));

		assertThat(new SecretCipher(keyOf(32), false).decrypt(sealed)).isEqualTo("\0".repeat(16));
	}

	@Test
	void theDevelopmentKeyNeedsTheDemo() {
		assertThat(new SecretCipher(SecretCipher.DEVELOPMENT_KEY, true)).isNotNull();

		assertThatIllegalStateException().isThrownBy(() -> new SecretCipher(SecretCipher.DEVELOPMENT_KEY, false))
			.withMessageContaining("ENCRYPTION_KEY");

		// A key of one's own needs no demo
		assertThat(new SecretCipher(keyOf(32), false)).isNotNull();
	}

	@ParameterizedTest(name = "{0} bytes")
	@ValueSource(ints = {1, 16, 24, 31, 33, 64})
	void aKeyMustBe32Bytes(int length) {
		String key = keyOf(length);

		assertThatIllegalStateException().isThrownBy(() -> new SecretCipher(key, true))
			.withMessageContaining("ENCRYPTION_KEY")
			.withMessageNotContaining(key);
	}

	@Test
	void anEmptyKeyIsRefused() {
		assertThatIllegalStateException().isThrownBy(() -> new SecretCipher("", true))
			.withMessageContaining("ENCRYPTION_KEY");
	}

	@Test
	void aKeyThatIsNotBase64IsRefused() {
		assertThatIllegalStateException().isThrownBy(() -> new SecretCipher("not Base64: a passphrase", true))
			.withMessageContaining("ENCRYPTION_KEY")
			.withMessageNotContaining("passphrase");
	}
}

package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.StandardCharsets;

/** The Base32 of RFC 4648 that phone apps take a setup key in: upper case, without padding. */
class Base32Test {

	static final byte[] DIGITS = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

	static final String ENCODED = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

	@Test
	void encodesInTheRfc4648AlphabetWithoutPadding() {
		assertThat(Base32.encode(DIGITS)).isEqualTo(ENCODED);
	}

	/** The test vectors of RFC 4648 section 10, which pads them to a multiple of eight characters. */
	@ParameterizedTest
	@CsvSource(value = { "'', ''", "f, MY", "fo, MZXQ", "foo, MZXW6", "foob, MZXW6YQ", "fooba, MZXW6YTB",
			"foobar, MZXW6YTBOI" })
	void encodesTheRfc4648VectorsWithoutTheirPadding(String text, String encoded) {
		assertThat(Base32.encode(text.getBytes(StandardCharsets.US_ASCII))).isEqualTo(encoded);
		assertThat(Base32.decode(encoded)).isEqualTo(text.getBytes(StandardCharsets.US_ASCII));
	}

	@Test
	void decodeReversesEncode() {
		assertThat(Base32.decode(ENCODED)).isEqualTo(DIGITS);
	}

	@Test
	void decodeIgnoresSpacesAndCase() {
		assertThat(Base32.decode("gezd gnbv gy3t qojq gezd gnbv gy3t qojq")).isEqualTo(DIGITS);
		assertThat(Base32.decode(" GezdGNBV Gy3tQOJQ GEZDGNBVGY3TQOJQ ")).isEqualTo(DIGITS);
		// the letter i, which a Turkish default locale would make a dotted capital with String.toUpperCase()
		assertThat(Base32.decode("mzxw6ytboi")).isEqualTo("foobar".getBytes(StandardCharsets.US_ASCII));
	}

	@Test
	void decodeRefusesAnythingOutsideTheAlphabet() {
		// 0, 1, 8 and 9 are not in it, and neither is padding; case is folded for the ASCII letters only, so the
		// Turkish dotless i, which Unicode makes an I, stays refused
		for (String text : new String[] { "GEZDGNB0", "GEZDGNB1", "GEZDGNB8", "GEZDGNB9", "MY======", "GEZ-DGNB",
				"GEZ\tDGNB", "GEZDGNBİ", "GEZDGNBı" }) {
			assertThatIllegalArgumentException().as(text).isThrownBy(() -> Base32.decode(text));
		}
	}

	@Test
	void aKeyIsShownInGroupsOfFourThatReadBack() {
		assertThat(Base32.inGroupsOfFour(ENCODED)).isEqualTo("GEZD GNBV GY3T QOJQ GEZD GNBV GY3T QOJQ");
		assertThat(Base32.decode(Base32.inGroupsOfFour(ENCODED))).isEqualTo(DIGITS);
		// the last group holds what is left
		assertThat(Base32.inGroupsOfFour("MZXW6YTBOI")).isEqualTo("MZXW 6YTB OI");
		assertThat(Base32.inGroupsOfFour("MZXW")).isEqualTo("MZXW");
		assertThat(Base32.inGroupsOfFour("M")).isEqualTo("M");
		assertThat(Base32.inGroupsOfFour("")).isEmpty();
	}

	@Test
	void theRefusalDoesNotRepeatTheText() {
		assertThatIllegalArgumentException().isThrownBy(() -> Base32.decode("SECRETKEY1"))
			.satisfies(e -> assertThat(e.getMessage()).doesNotContain("SECRETKEY"));
	}
}

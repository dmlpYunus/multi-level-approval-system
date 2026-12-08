package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;

/** RFC 6238 codes: HMAC-SHA1, six digits, steps of 30 seconds. */
class TotpTest {

	/** The SHA-1 seed of RFC 6238 appendix B: the ASCII bytes of twenty digits. */
	static final byte[] SEED = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

	/**
	 * The appendix lists eight digits for each time (94287082, 07081804, 14050471, 89005924, 69279037); the six-digit
	 * codes are the last six of them, leading zeros kept.
	 */
	@ParameterizedTest
	@CsvSource({ "59, 287082", "1111111109, 081804", "1111111111, 050471", "1234567890, 005924",
			"2000000000, 279037" })
	void matchesTheRfc6238Vectors(long unixSeconds, String code) {
		assertThat(Totp.code(SEED, Totp.stepAt(Instant.ofEpochSecond(unixSeconds)))).isEqualTo(code);
	}

	@Test
	void aStepIsThirtySecondsOfUnixTime() {
		assertThat(Totp.STEP).isEqualTo(Duration.ofSeconds(30));
		assertThat(Totp.stepAt(Instant.ofEpochSecond(0))).isZero();
		assertThat(Totp.stepAt(Instant.ofEpochSecond(29))).isZero();
		assertThat(Totp.stepAt(Instant.ofEpochSecond(30))).isEqualTo(1);
		assertThat(Totp.stepAt(Instant.ofEpochSecond(59))).isEqualTo(1);
		assertThat(Totp.stepAt(Instant.ofEpochSecond(60))).isEqualTo(2);
		assertThat(Totp.stepAt(Instant.ofEpochSecond(1_111_111_109))).isEqualTo(37_037_036);
		// a fraction of a second belongs to the step of its whole seconds
		assertThat(Totp.stepAt(Instant.ofEpochSecond(59, 999_999_999))).isEqualTo(1);
	}

	@Test
	void aStepEndsWhereTheNextOneBegins() {
		assertThat(Totp.endOf(0)).isEqualTo(Instant.ofEpochSecond(30));
		assertThat(Totp.endOf(1)).isEqualTo(Instant.ofEpochSecond(60));
		Instant at = Instant.parse("2026-01-01T10:00:10Z");
		assertThat(Totp.endOf(Totp.stepAt(at))).isEqualTo(Instant.parse("2026-01-01T10:00:30Z"));
		assertThat(Totp.stepAt(Totp.endOf(Totp.stepAt(at)))).isEqualTo(Totp.stepAt(at) + 1);
	}

	@Test
	void aCodeIsSixAsciiDigitsWithLeadingZeros() {
		List<String> codes = IntStream.range(0, 2_000).mapToObj(step -> Totp.code(SEED, step)).toList();

		assertThat(codes).allMatch(code -> code.matches("[0-9]{6}"));
		assertThat(codes).anyMatch(code -> code.startsWith("0"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "482913", "482 913", " 482913 ", "482913\n", "4 8 2 9 1 3", "\t482 \t 913  ", "482\u00A0913",
			"482\u202F913" })
	void aCodeIsReadWhateverWhitespaceSurroundsOrSplitsIt(String typed) {
		assertThat(Totp.typedCode(typed)).contains("482913");
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { " ", " \t\n ", "48291", "4829131", "482 913 1", "482-913", "48291a", "٤٨٢٩١٣",
			"482\u200B913" })
	void anythingElseIsNoCode(String typed) {
		assertThat(Totp.typedCode(typed)).isEmpty();
	}

	@Test
	void aLongTextIsReadLikeAShortOne() {
		assertThat(Totp.typedCode("7".repeat(1_000_000))).isEmpty();
		assertThat(Totp.typedCode("x".repeat(1_000_000))).isEmpty();
		assertThat(Totp.typedCode(" ".repeat(1_000_000) + "482913" + " ".repeat(1_000_000))).contains("482913");
	}

	@Test
	void theSetupLinkNamesTheIssuerTheAccountAndTheSettingsOfTheCodes() {
		String link = Totp.setupLink("Multi-Level Approval System", "first.admin", "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");

		// what authenticator apps open: the settings are the ones the codes are worked out with
		assertThat(link).isEqualTo("otpauth://totp/Multi-Level%20Approval%20System:first.admin"
				+ "?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Multi-Level%20Approval%20System"
				+ "&algorithm=SHA1&digits=6&period=30");
		assertThat(link).contains("digits=" + Totp.DIGITS, "period=" + Totp.STEP.toSeconds());
	}

	@Test
	void theSetupLinkEncodesWhatCannotStandInALink() {
		String link = Totp.setupLink("Ayşe & Co", "ayşe şahin:admin@example.com", "MZXW6YTB");

		assertThat(link).startsWith("otpauth://totp/Ay%C5%9Fe%20%26%20Co:ay%C5%9Fe%20%C5%9Fahin%3Aadmin%40example.com?")
			.contains("&issuer=Ay%C5%9Fe%20%26%20Co&")
			.doesNotContain(" ", "+");
	}

	@Test
	void anotherSecretShowsAnotherCode() {
		byte[] other = "98765432109876543210".getBytes(StandardCharsets.US_ASCII);

		assertThat(Totp.code(other, 1)).isNotEqualTo(Totp.code(SEED, 1));
		assertThat(Totp.code(SEED, 1)).isNotEqualTo(Totp.code(SEED, 2));
	}
}

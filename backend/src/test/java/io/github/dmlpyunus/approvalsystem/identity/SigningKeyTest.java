package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import org.junit.jupiter.api.Test;

/** Which secrets may sign access tokens. */
class SigningKeyTest {

	@Test
	void aShortSecretIsRefused() {
		assertThatIllegalStateException().isThrownBy(() -> SecurityConfiguration.signingKey("too-short", true))
			.withMessageContaining("at least 32 bytes");
	}

	@Test
	void thePublicDevelopmentSecretIsAcceptedOnlyWithTheDemoData() {
		assertThat(SecurityConfiguration.signingKey(SecurityConfiguration.DEVELOPMENT_SECRET, true)).isNotNull();

		assertThatIllegalStateException()
			.isThrownBy(() -> SecurityConfiguration.signingKey(SecurityConfiguration.DEVELOPMENT_SECRET, false))
			.withMessageContaining("JWT_SECRET");
	}

	@Test
	void aSecretOfYourOwnIsAcceptedEitherWay() {
		assertThat(SecurityConfiguration.signingKey("a-secret-of-our-own-that-is-long-enough", false)).isNotNull();
	}
}

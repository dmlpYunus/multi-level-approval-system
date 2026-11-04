package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.util.Base64;

/** What a connected system's key is made of, and what the database keeps of it. */
class SystemKeyTest {

	@Test
	void aKeyIsThePrefixAnd256RandomBits() {
		String key = SystemKey.generate();

		assertThat(key).startsWith("mlas_").hasSize(48);
		assertThat(Base64.getUrlDecoder().decode(key.substring("mlas_".length()))).hasSize(32);
		assertThat(SystemKey.generate()).isNotEqualTo(key);
	}

	@Test
	void theHashIsTheSha256OfTheKey() {
		// printf 'mlas_demo_announcements_not_a_secret' | shasum -a 256
		assertThat(SystemKey.hash("mlas_demo_announcements_not_a_secret"))
			.isEqualTo("e0acc373be734a3d368a38e5367e51211f4df7b6b693d955e7bfe27ad6dd261c");
	}
}

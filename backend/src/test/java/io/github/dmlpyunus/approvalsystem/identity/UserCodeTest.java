package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.approval.UserId;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** How long code entry stays closed after each run of wrong codes, with no database. */
class UserCodeTest {

	private static final Instant START = Instant.parse("2026-12-01T10:00:00Z");

	@Test
	void locksGrowFiveTenTwentyMinutes() {
		UserCode code = linked();

		assertThat(lockAfterFiveWrongCodesAt(code, START)).isEqualTo(START.plus(Duration.ofMinutes(5)));
		Instant second = START.plus(Duration.ofHours(1));
		assertThat(lockAfterFiveWrongCodesAt(code, second)).isEqualTo(second.plus(Duration.ofMinutes(10)));
		Instant third = START.plus(Duration.ofHours(2));
		assertThat(lockAfterFiveWrongCodesAt(code, third)).isEqualTo(third.plus(Duration.ofMinutes(20)));
	}

	@Test
	void lockIsAtMostOneDay() {
		UserCode code = linked();
		for (int round = 1; round <= 20; round++) {
			assertThat(lockAfterFiveWrongCodesAt(code, START))
				.isBeforeOrEqualTo(START.plus(Duration.ofDays(1)));
		}

		assertThat(lockAfterFiveWrongCodesAt(code, START)).isEqualTo(START.plus(Duration.ofDays(1)));
	}

	@Test
	void anAcceptedCodeStartsTheLocksAgain() {
		UserCode code = linked();
		lockAfterFiveWrongCodesAt(code, START);
		lockAfterFiveWrongCodesAt(code, START);

		code.accepted(7);

		assertThat(lockAfterFiveWrongCodesAt(code, START)).isEqualTo(START.plus(Duration.ofMinutes(5)));
	}

	@Test
	void aLinkedCodeIsNotSetUpAgain() {
		assertThatThrownBy(() -> linked().restart("x")).isInstanceOf(IllegalStateException.class);
	}

	/** Five wrong codes in a row at {@code now}; the moment code entry opens again. */
	private static Instant lockAfterFiveWrongCodesAt(UserCode code, Instant now) {
		for (int attempt = 1; attempt <= 4; attempt++) {
			assertThat(code.refused(now)).isFalse();
		}
		assertThat(code.refused(now)).isTrue();
		assertThat(code.lockedAt(now)).isTrue();
		return code.lockedUntil();
	}

	private static UserCode linked() {
		return UserCode.linked(new UserId(UUID.randomUUID()), "sealed", START);
	}
}

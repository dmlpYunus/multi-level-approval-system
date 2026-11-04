package io.github.dmlpyunus.approvalsystem;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;

class ClockConfigurationTest {

	@Test
	void theClockTicksInWholeMicrosecondsAsPostgreSqlStoresTime() {
		Clock clock = new ClockConfiguration().clock();

		// The JDK clock reads nanoseconds on Linux and microseconds on macOS. With nanoseconds, a time that an answer
		// shows before the commit differs from what a later read returns, because the database keeps microseconds
		List<Instant> instants = IntStream.range(0, 500).mapToObj(call -> clock.instant()).toList();

		assertThat(instants).hasSize(500).allSatisfy(instant -> assertThat(instant.getNano() % 1_000).isZero());
	}
}

package io.github.dmlpyunus.approvalsystem;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.events.EventPublication;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** When an event that has not reached its listener is handed over again. */
class EventResubmissionTest {

	static final Instant PUBLISHED = Instant.parse("2026-11-01T10:00:00Z");

	@Test
	void anEventGetsAMinuteBeforeItIsHandedOverAgain() {
		EventPublication published = publication(1, PUBLISHED);

		assertThat(EventResubmission.due(published, PUBLISHED.plusSeconds(59))).isFalse();
		assertThat(EventResubmission.due(published, PUBLISHED.plusSeconds(60))).isTrue();
	}

	@Test
	void eachAttemptWaitsTwiceAsLongAsTheOneBeforeAndAtMostAnHour() {
		assertThat(EventResubmission.waitAfter(1)).isEqualTo(Duration.ofMinutes(1));
		assertThat(EventResubmission.waitAfter(2)).isEqualTo(Duration.ofMinutes(2));
		assertThat(EventResubmission.waitAfter(3)).isEqualTo(Duration.ofMinutes(4));
		assertThat(EventResubmission.waitAfter(7)).isEqualTo(Duration.ofHours(1));
		assertThat(EventResubmission.waitAfter(1000)).isEqualTo(Duration.ofHours(1));
	}

	@Test
	void theWaitCountsFromTheLastTimeTheEventWasHandedOver() {
		Instant handedOver = PUBLISHED.plus(Duration.ofMinutes(10));
		EventPublication resubmitted = publication(3, handedOver);

		assertThat(EventResubmission.due(resubmitted, handedOver.plus(Duration.ofMinutes(3)))).isFalse();
		assertThat(EventResubmission.due(resubmitted, handedOver.plus(Duration.ofMinutes(4)))).isTrue();
	}

	static EventPublication publication(int attempts, Instant lastResubmission) {
		return new EventPublication() {

			public UUID getIdentifier() {
				return UUID.randomUUID();
			}

			public Object getEvent() {
				return "event";
			}

			public Instant getPublicationDate() {
				return PUBLISHED;
			}

			public Optional<Instant> getCompletionDate() {
				return Optional.empty();
			}

			public Status getStatus() {
				return Status.FAILED;
			}

			public Instant getLastResubmissionDate() {
				return lastResubmission;
			}

			public int getCompletionAttempts() {
				return attempts;
			}
		};
	}
}

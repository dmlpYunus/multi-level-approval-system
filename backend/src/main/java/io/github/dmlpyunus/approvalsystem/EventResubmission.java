package io.github.dmlpyunus.approvalsystem;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.modulith.events.EventPublication;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Hands an event that did not reach one of its listeners to that listener again: the listener failed, Kafka was
 * down, or the application stopped before an asynchronous listener ran. Without it, an order approved while Kafka
 * was down would stay approved and never go to the exchange.
 * <p>
 * Every listener can take the same event twice: an order ignores an outcome it already has, and the exchange answers
 * an order it has seen before with its first answer. A listener that keeps failing is tried again less and less
 * often, and at least once an hour.
 * <p>
 * It works through {@link IncompleteEventPublications}, which Modulith 2.2 deprecates for
 * {@code FailedEventPublications}. That one hands over only the publications marked failed, and one that a stop left
 * in flight is marked so by a staleness monitor alone, which this application does not run.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty(name = "app.events.resubmission.enabled", matchIfMissing = true)
@SuppressWarnings("removal") // IncompleteEventPublications, as the last paragraph above says
class EventResubmission {

	/** How long an event may take before it is handed over again. The wait doubles with each attempt. */
	static final Duration FIRST_WAIT = Duration.ofMinutes(1);

	static final Duration LONGEST_WAIT = Duration.ofHours(1);

	private final IncompleteEventPublications publications;

	private final Clock clock;

	EventResubmission(IncompleteEventPublications publications, Clock clock) {
		this.publications = publications;
		this.clock = clock;
	}

	@Scheduled(fixedDelayString = "${app.events.resubmission.interval:30s}")
	void resubmit() {
		Instant now = clock.instant();
		publications.resubmitIncompletePublications(publication -> due(publication, now));
	}

	/** Whether an incomplete publication has waited long enough since it was published or last handed over. */
	static boolean due(EventPublication publication, Instant now) {
		Instant last = publication.getLastResubmissionDate() == null ? publication.getPublicationDate()
				: publication.getLastResubmissionDate();
		return !now.isBefore(last.plus(waitAfter(publication.getCompletionAttempts())));
	}

	static Duration waitAfter(int attempts) {
		Duration wait = FIRST_WAIT.multipliedBy(1L << Math.clamp(attempts - 1, 0, 6));
		return wait.compareTo(LONGEST_WAIT) > 0 ? LONGEST_WAIT : wait;
	}
}

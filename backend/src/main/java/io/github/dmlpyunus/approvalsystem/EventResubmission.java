package io.github.dmlpyunus.approvalsystem;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.modulith.events.EventPublication;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Predicate;

/**
 * Hands an event that did not reach one of its listeners to that listener again: the listener failed, Kafka was
 * down, or the application stopped before an asynchronous listener ran. Without it, an order approved while Kafka
 * was down would stay approved and never go to the exchange.
 * <p>
 * It hands over the publications marked failed. A listener that throws marks its own. One that a stop left on its
 * way to a listener is marked by Modulith's staleness check, after the times under
 * {@code spring.modulith.events.staleness} in application.yml.
 * <p>
 * Every listener can take the same event twice: an order ignores an outcome it already has, and the exchange answers
 * an order it has seen before with its first answer. A listener that keeps failing is tried again less and less
 * often, and at least once an hour.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty(name = "app.events.resubmission.enabled", matchIfMissing = true)
class EventResubmission {

	/** How long an event may take before it is handed over again. The wait doubles with each attempt. */
	static final Duration FIRST_WAIT = Duration.ofMinutes(1);

	static final Duration LONGEST_WAIT = Duration.ofHours(1);

	/**
	 * Every failed publication is read at each run. Which of them are due is decided once they are read, so a batch of
	 * the oldest, none of them due yet, would keep the ones behind it from being looked at.
	 */
	static final int EVERY_FAILED_PUBLICATION = Integer.MAX_VALUE;

	private final FailedEventPublications publications;

	private final Clock clock;

	EventResubmission(FailedEventPublications publications, Clock clock) {
		this.publications = publications;
		this.clock = clock;
	}

	@Scheduled(fixedDelayString = "${app.events.resubmission.interval:30s}")
	void resubmit() {
		resubmit(publication -> true);
	}

	/** The same run, handing over only the due publications that {@code only} accepts. */
	void resubmit(Predicate<EventPublication> only) {
		Instant now = clock.instant();
		publications.resubmit(ResubmissionOptions.defaults()
			.withBatchSize(EVERY_FAILED_PUBLICATION)
			.withFilter(publication -> only.test(publication) && due(publication, now)));
	}

	/** Whether a failed publication has waited long enough since it was published or last handed over. */
	static boolean due(EventPublication publication, Instant now) {
		return !now.isBefore(publication.getLastPublicationDate().plus(waitAfter(publication.getCompletionAttempts())));
	}

	static Duration waitAfter(int attempts) {
		Duration wait = FIRST_WAIT.multipliedBy(1L << Math.clamp(attempts - 1, 0, 6));
		return wait.compareTo(LONGEST_WAIT) > 0 ? LONGEST_WAIT : wait;
	}
}

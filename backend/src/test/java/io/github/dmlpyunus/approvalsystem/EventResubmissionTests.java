package io.github.dmlpyunus.approvalsystem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * An event its listener failed on is handed to the listener again, so a passing failure does not lose it, and so is
 * one that a stop left on its way to the listener. The staleness check looks every second here, not every minute.
 */
@SpringBootTest(properties = "spring.modulith.events.staleness.check-interval=1s")
@Import({ TestcontainersConfiguration.class, EventResubmissionTests.FlakyListener.class })
class EventResubmissionTests {

	static final Duration PATIENCE = Duration.ofSeconds(30);

	@Autowired FailedEventPublications publications;
	@Autowired ApplicationEventPublisher events;
	@Autowired TransactionTemplate transactions;
	@Autowired JdbcTemplate jdbc;
	@Autowired FlakyListener listener;

	@Test
	void anEventItsListenerFailedOnIsHandedOverAgain() {
		Probe probe = new Probe(UUID.randomUUID());
		transactions.executeWithoutResult(status -> events.publishEvent(probe));
		await().atMost(PATIENCE).until(() -> listener.calls(probe) == 1);

		// the scheduled job is off in tests; this is its run two minutes later
		resubmitTwoMinutesLater(probe);

		await().atMost(PATIENCE).until(() -> listener.handled(probe));
		assertThat(listener.calls(probe)).isEqualTo(2);
	}

	@Test
	void anEventAStopLeftOnItsWayToTheListenerIsMarkedFailedAndHandedOverAgain() {
		Probe probe = new Probe(UUID.randomUUID());
		transactions.executeWithoutResult(status -> events.publishEvent(probe));
		await().atMost(PATIENCE).until(() -> "FAILED".equals(status(probe)));

		// as a stop leaves it: the listener's attempt began ten minutes ago, the backend went down while it ran, and
		// nothing marked the outcome
		jdbc.update("UPDATE event_publication SET status = 'PROCESSING', "
				+ "publication_date = publication_date - interval '10 minutes', "
				+ "last_resubmission_date = last_resubmission_date - interval '10 minutes' "
				+ "WHERE serialized_event LIKE ?",
				"%" + probe.id() + "%");

		// only the staleness check marks it failed again, past the five minutes that a listener may take
		await().atMost(PATIENCE).until(() -> "FAILED".equals(status(probe)));
		resubmitTwoMinutesLater(probe);

		await().atMost(PATIENCE).until(() -> listener.handled(probe));
		assertThat(listener.calls(probe)).isEqualTo(2);
	}

	private void resubmitTwoMinutesLater(Probe probe) {
		Instant later = Clock.offset(Clock.systemUTC(), Duration.ofMinutes(2)).instant();
		// only the probe's publication: another test's failed one is not replayed
		publications.resubmit(ResubmissionOptions.defaults()
			.withBatchSize(EventResubmission.EVERY_FAILED_PUBLICATION)
			.withFilter(publication -> publication.getEvent() instanceof Probe sent && sent.id().equals(probe.id())
				&& EventResubmission.due(publication, later)));
	}

	/** The status of the probe's publication to the flaky listener. */
	private String status(Probe probe) {
		return jdbc.queryForObject("SELECT status FROM event_publication WHERE serialized_event LIKE ?", String.class,
				"%" + probe.id() + "%");
	}

	record Probe(UUID id) {
	}

	/**
	 * Fails the first time it gets a probe, as a listener does while what it needs is down. Read through its methods:
	 * the bean is a proxy.
	 */
	static class FlakyListener {

		private final Map<UUID, AtomicInteger> attempts = new ConcurrentHashMap<>();
		private final Map<UUID, Boolean> handled = new ConcurrentHashMap<>();

		@ApplicationModuleListener
		void on(Probe probe) {
			if (attempts.computeIfAbsent(probe.id(), id -> new AtomicInteger()).incrementAndGet() == 1) {
				throw new IllegalStateException("not reachable yet");
			}
			handled.put(probe.id(), true);
		}

		int calls(Probe probe) {
			AtomicInteger count = attempts.get(probe.id());
			return count == null ? 0 : count.get();
		}

		boolean handled(Probe probe) {
			return handled.containsKey(probe.id());
		}
	}
}

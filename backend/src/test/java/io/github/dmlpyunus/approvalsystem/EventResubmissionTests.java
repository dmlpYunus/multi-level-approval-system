package io.github.dmlpyunus.approvalsystem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** An event its listener failed on is handed to the listener again, so a passing failure does not lose it. */
@SpringBootTest
@Import({ TestcontainersConfiguration.class, EventResubmissionTests.FlakyListener.class })
class EventResubmissionTests {

	static final Duration PATIENCE = Duration.ofSeconds(30);

	@SuppressWarnings("removal") // the type EventResubmission works through, as its comment says
	@Autowired IncompleteEventPublications publications;
	@Autowired ApplicationEventPublisher events;
	@Autowired TransactionTemplate transactions;
	@Autowired FlakyListener listener;

	@Test
	void anEventItsListenerFailedOnIsHandedOverAgain() {
		Probe probe = new Probe(UUID.randomUUID());
		transactions.executeWithoutResult(status -> events.publishEvent(probe));
		await().atMost(PATIENCE).until(() -> listener.calls(probe) == 1);

		// the scheduled job is off in tests; this is its run two minutes later
		new EventResubmission(publications, Clock.offset(Clock.systemUTC(), Duration.ofMinutes(2))).resubmit();

		await().atMost(PATIENCE).until(() -> listener.handled(probe));
		assertThat(listener.calls(probe)).isEqualTo(2);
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

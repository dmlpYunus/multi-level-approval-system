package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jayway.jsonpath.JsonPath;
import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalGranted;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import io.github.dmlpyunus.approvalsystem.integration.ConnectedSystems.RegisteredSystem;
import io.github.dmlpyunus.approvalsystem.integration.SystemAdministration.RenewedKey;
import io.github.dmlpyunus.approvalsystem.integration.WebhookReceiver.Call;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

/**
 * The outcome of a request reaching the webhook of the system it came from, signed, over real HTTP, to receivers that
 * answer as each test tells them to. The database is shared with the other tests, so every test registers systems of
 * its own and sends requests under ids of its own.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class WebhookTests {

	static final Duration PATIENCE = Duration.ofSeconds(30);

	@Autowired ConnectedSystems systems;
	@Autowired SystemAdministration administration;
	@Autowired ApprovalService approvals;
	@Autowired FailedEventPublications publications;
	@Autowired JdbcTemplate jdbc;

	// Level 1 asks for one approval, from an approver at level 1 or above
	final UserId requester = new UserId(DemoUsers.REQUESTER);
	final UserId approver = new UserId(DemoUsers.APPROVER_LEVEL_2);

	@Test
	void theOutcomeReachesTheWebhookSigned() throws IOException {
		try (WebhookReceiver receiver = WebhookReceiver.answering(204)) {
			RegisteredSystem system = register(receiver);
			String id = "w-" + UUID.randomUUID();
			Instant before = Instant.now();
			RequestId request = submit(system, id);

			approvals.approve(request, approver);

			await().atMost(PATIENCE).until(() -> receiver.calls().size() == 1);
			Call call = receiver.calls().getFirst();
			Map<String, Object> body = JsonPath.read(call.body(), "$");
			// Exactly this: no level, no approver, no reason
			assertThat(body).containsOnlyKeys("event", "requestId", "type", "id", "occurredAt")
				.containsEntry("event", "APPROVED")
				.containsEntry("requestId", request.value().toString())
				.containsEntry("type", system.code())
				.containsEntry("id", id);
			assertThat(Instant.parse((String) body.get("occurredAt"))).isBetween(before, Instant.now());
			assertThat(call.contentType()).isEqualTo("application/json");
			assertThat(call.id()).isEqualTo(request.value().toString());
			assertThat(Long.parseLong(call.timestamp())).isBetween(before.getEpochSecond(),
					Instant.now().getEpochSecond());
			assertThat(call.signature()).isEqualTo(signatureOf(call, system));
			// Answered with a 2xx: nothing is left to hand over again
			await().atMost(PATIENCE).until(() -> delivered(request));
		}
	}

	@Test
	void aFailedDeliveryIsHandedOverAgain() throws IOException {
		// The first try is answered 503, which is logged as a warning by design: it is collected, not printed
		try (WebhookReceiver receiver = WebhookReceiver.answering(503, 204);
				CollectedWarnings warnings = new CollectedWarnings()) {
			RegisteredSystem system = register(receiver);
			RequestId request = submit(system, "w-" + UUID.randomUUID());
			approvals.approve(request, approver);
			// The first delivery came back with an error, and is left for a later try
			await().atMost(PATIENCE).until(() -> receiver.calls().size() == 1 && failed(request));
			awaitWarningOf(warnings, request);

			// Only this request's event: the failures of the other tests share the database
			resubmit(request);

			await().atMost(PATIENCE).until(() -> receiver.calls().size() == 2);
			// The same message again, signed anew, so that the receiver can tell it has seen it
			assertThat(receiver.calls()).extracting(Call::id).containsOnly(request.value().toString());
			assertThat(receiver.calls()).extracting(Call::body).containsOnly(receiver.calls().getFirst().body());
			assertThat(receiver.calls())
				.allSatisfy(call -> assertThat(call.signature()).isEqualTo(signatureOf(call, system)));

			// Delivered: it is not handed over a third time
			await().atMost(PATIENCE).until(() -> delivered(request));
			resubmit(request);
			await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(5))
				.until(() -> receiver.calls().size() == 2);
		}
	}

	@Test
	void aDeliveryHandedOverAfterAKeyRenewalIsSignedWithTheSecretThatIsCurrentThen() throws IOException {
		// The first try is answered 503, which is logged as a warning by design: it is collected, not printed
		try (WebhookReceiver receiver = WebhookReceiver.answering(503, 204);
				CollectedWarnings warnings = new CollectedWarnings()) {
			RegisteredSystem system = register(receiver);
			RequestId request = submit(system, "w-" + UUID.randomUUID());
			approvals.approve(request, approver);
			await().atMost(PATIENCE).until(() -> receiver.calls().size() == 1 && failed(request));
			// ... and it is the warning for this delivery that was collected
			awaitWarningOf(warnings, request);

			// An admin renews the key while the delivery waits to be tried again: the system holds the new secret now
			RenewedKey renewed = administration.renewKey(DemoUsers.ADMIN, system.id());
			resubmit(request);

			await().atMost(PATIENCE).until(() -> receiver.calls().size() == 2);
			Call first = receiver.calls().get(0);
			Call again = receiver.calls().get(1);
			// The first try was signed with the secret that was current then ...
			assertThat(first.signature()).isEqualTo(signatureOf(first, system.webhookSecret()));
			// ... and the one after the renewal with the one that is current now, which the receiver can check, and not
			// with the old one
			assertThat(again.id()).isEqualTo(first.id());
			assertThat(again.signature()).isEqualTo(signatureOf(again, renewed.webhookSecret()))
				.isNotEqualTo(signatureOf(again, system.webhookSecret()));
			await().atMost(PATIENCE).until(() -> delivered(request));
		}
	}

	@Test
	@ExtendWith(OutputCaptureExtension.class)
	void aFailedDeliveryIsOneWarningLineAndNotAStackTrace(CapturedOutput output) throws IOException {
		try (WebhookReceiver receiver = WebhookReceiver.answering(503, 204)) {
			RegisteredSystem system = register(receiver);
			RequestId request = submit(system, "w-" + UUID.randomUUID());

			approvals.approve(request, approver);

			await().atMost(PATIENCE).until(() -> receiver.calls().size() == 1 && failed(request));
			String failure = "Webhook " + request.value() + " was answered with 503";
			// What went wrong is one line, as a warning: the delivery is tried again, so it is no error of the
			// application. (Modulith says on its own, at INFO, that it leaves the publication incomplete.)
			await().atMost(Duration.ofSeconds(10)).until(() -> output.getAll().lines()
				.anyMatch(line -> line.contains("WARN") && line.contains(failure)));
			assertThat(output.getAll().lines().filter(line -> line.contains("WARN") && line.contains(failure)))
				.hasSize(1);
			// ... and not the trace of the exception, nor Spring's line for an async method that failed
			assertThat(output.getAll().lines()).noneMatch(line -> line.startsWith(WebhookFailed.class.getName()))
				.noneMatch(line -> line.contains("Unexpected exception occurred invoking async method")
						&& line.contains("Webhooks"));

			// Delivered after all, so that nothing is left for the test that hands over every event that did not arrive
			resubmit(request);
			await().atMost(PATIENCE).until(() -> delivered(request));
		}
	}

	@Test
	void aHangingWebhookDoesNotHoldUpAnother() throws IOException {
		CountDownLatch answer = new CountDownLatch(1);
		try (WebhookReceiver hanging = WebhookReceiver.hangingUntil(answer, Duration.ofSeconds(15));
				WebhookReceiver prompt = WebhookReceiver.answering(204)) {
			RequestId held = submit(register(hanging), "w-" + UUID.randomUUID());
			RequestId other = submit(register(prompt), "w-" + UUID.randomUUID());
			long start = System.nanoTime();

			approvals.approve(held, approver);

			// The decision does not wait for the receiver, which holds its answer for up to 15 seconds. This bound stays
			// at 5 seconds, below the 30 seconds of the waits: it says the decision did not wait, not that something
			// arrived in time
			assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
			// The delivery is under way, and stays so
			await().atMost(PATIENCE).until(() -> hanging.calls().size() == 1);
			// ... without a database connection held in a transaction meanwhile
			assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE state = 'idle in transaction' "
					+ "AND query LIKE '%connected_system%'", Integer.class)).isZero();

			approvals.approve(other, approver);

			await().atMost(PATIENCE).until(() -> prompt.calls().size() == 1);
			assertThat(prompt.calls().getFirst().id()).isEqualTo(other.value().toString());

			// The first receiver answers after all, in time, and that delivery is done too
			answer.countDown();
			await().atMost(PATIENCE).until(() -> delivered(held));
		}
	}

	@Test
	void aClosedSystemStillHearsHowItsRequestEnded() throws IOException {
		try (WebhookReceiver receiver = WebhookReceiver.answering(204)) {
			RegisteredSystem system = register(receiver);
			RequestId request = submit(system, "w-" + UUID.randomUUID());
			administration.close(DemoUsers.ADMIN, system.id());

			approvals.approve(request, approver);

			await().atMost(PATIENCE).until(() -> receiver.calls().size() == 1);
			assertThat(receiver.calls().getFirst().id()).isEqualTo(request.value().toString());
			await().atMost(PATIENCE).until(() -> delivered(request));
		}
	}

	/**
	 * Collects what AsyncConfiguration logs of a failed delivery, where it would write it, so that a test whose first
	 * delivery fails by design leaves the output of the run as it was. The log call is made on the thread of the
	 * delivery and the list is read on the one of the test, so it is a list that is safe to be shared like that.
	 */
	private static final class CollectedWarnings implements AutoCloseable {

		/** The logger of AsyncConfiguration, which is not visible from here. */
		private final Logger logger = (Logger) LoggerFactory
			.getLogger("io.github.dmlpyunus.approvalsystem.AsyncConfiguration");
		private final ListAppender<ILoggingEvent> collected = new ListAppender<>();

		CollectedWarnings() {
			collected.list = new CopyOnWriteArrayList<>();
			collected.start();
			logger.addAppender(collected);
			logger.setAdditive(false);
		}

		List<String> messages() {
			return collected.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
		}

		@Override
		public void close() {
			logger.detachAppender(collected);
			logger.setAdditive(true);
			collected.stop();
		}
	}

	/**
	 * Waits until the warning for a delivery of the request that was answered 503 is collected: it is logged just
	 * after the event is left incomplete, so it can come after the test saw that, and must be in before the collector
	 * is closed.
	 */
	private static void awaitWarningOf(CollectedWarnings warnings, RequestId request) {
		await().atMost(PATIENCE)
			.until(() -> warnings.messages().contains("Webhook " + request.value() + " was answered with 503"));
	}

	/** Registers a system of its own, whose webhook is {@code receiver}. */
	private RegisteredSystem register(WebhookReceiver receiver) {
		return systems.register("Webhook testi", "Test talebi", null, "hook-" + UUID.randomUUID().toString().substring(0, 8),
				receiver.url());
	}

	/** Opens the system's request {@code id}, which one approval grants. */
	private RequestId submit(RegisteredSystem system, String id) {
		return approvals.submit(SubjectRef.of(system.code(), id), 1, requester, "Test talebi");
	}

	/** The signature a receiver works out for a call from the system's secret and what it received. */
	private static String signatureOf(Call call, RegisteredSystem system) {
		return signatureOf(call, system.webhookSecret());
	}

	private static String signatureOf(Call call, String secret) {
		return WebhookSignature.sign(secret, call.id(), Long.parseLong(call.timestamp()), call.body());
	}

	/**
	 * Hands the request's granted event over again to the listeners that failed on it. Every failed publication is
	 * read, as the scheduled job reads them: the failures of the other tests are older, and a batch could hold only
	 * them.
	 */
	private void resubmit(RequestId request) {
		publications.resubmit(ResubmissionOptions.defaults()
			.withBatchSize(Integer.MAX_VALUE)
			.withFilter(publication -> publication.getEvent() instanceof ApprovalGranted granted
					&& granted.requestId().equals(request)));
	}

	/** Whether the request's webhook was tried and left to be sent again. */
	private boolean failed(RequestId request) {
		return webhookPublications(request, "status = 'FAILED'") == 1;
	}

	/**
	 * Whether the request's webhook was delivered, as far as the event publication registry knows: the registry deletes
	 * a publication once its listener has it. Asked after the decision, which stored the publication.
	 */
	private boolean delivered(RequestId request) {
		return webhookPublications(request, "TRUE") == 0;
	}

	private int webhookPublications(RequestId request, String condition) {
		return jdbc.queryForObject("SELECT count(*) FROM event_publication WHERE listener_id LIKE '%Webhooks.on%' "
				+ "AND serialized_event LIKE ? AND " + condition, Integer.class, "%" + request.value() + "%");
	}
}

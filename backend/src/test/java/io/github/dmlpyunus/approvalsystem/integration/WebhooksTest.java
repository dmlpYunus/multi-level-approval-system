package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalCancelled;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalExpired;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalGranted;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRejected;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.integration.ConnectedSystems.WebhookTarget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.scheduling.annotation.Async;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.lang.reflect.Method;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** What a webhook says about each way a request can end, with no application around it. */
class WebhooksTest {

	static final RequestId REQUEST = new RequestId(UUID.fromString("5f9c1d6e-0e0b-4f0e-8d33-6d7a7d6f3c11"));
	static final SubjectRef SUBJECT = SubjectRef.of("price-change", "p-42");
	static final Instant AT = Instant.parse("2026-11-04T10:15:30.123456Z");
	static final WebhookTarget TARGET = new WebhookTarget(URI.create("https://shop.example.com/hooks/approval"),
			"whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw");
	static final String REASON = "Müşteri şikayeti, yönetici onayı";

	/** What the sender was asked to send. */
	record Sent(URI url, String secret, String messageId, String body) {
	}

	final List<Sent> sent = new ArrayList<>();
	RuntimeException refusal;

	/** Finds a target for the code of {@link #SUBJECT} only. */
	final ConnectedSystems systems = new ConnectedSystems(null, null, null, null, false) {

		@Override
		Optional<WebhookTarget> webhookOf(String code) {
			return code.equals(SUBJECT.type()) ? Optional.of(TARGET) : Optional.empty();
		}
	};

	final WebhookSender sender = new WebhookSender(Duration.ofSeconds(1), Clock.systemUTC()) {

		@Override
		void send(URI url, String secret, String messageId, String body) {
			if (refusal != null) {
				throw refusal;
			}
			sent.add(new Sent(url, secret, messageId, body));
		}
	};

	final Webhooks webhooks = new Webhooks(systems, sender);

	/**
	 * The ways a request ends, with everything an event holds that a requester must not hear: who bypassed the
	 * approvers or rejected as an admin, and why.
	 */
	static Stream<Arguments> endings() {
		UserId admin = UserId.random();
		return Stream.of(
				arguments("APPROVED", (Consumer<Webhooks>) webhooks -> webhooks
					.on(new ApprovalGranted(REQUEST, SUBJECT, admin, REASON, AT))),
				arguments("REJECTED", (Consumer<Webhooks>) webhooks -> webhooks
					.on(new ApprovalRejected(REQUEST, SUBJECT, admin, REASON, AT))),
				arguments("EXPIRED", (Consumer<Webhooks>) webhooks -> webhooks
					.on(new ApprovalExpired(REQUEST, SUBJECT, AT))),
				arguments("CANCELLED", (Consumer<Webhooks>) webhooks -> webhooks
					.on(new ApprovalCancelled(REQUEST, SUBJECT, UserId.random(), AT))));
	}

	@ParameterizedTest
	@MethodSource("endings")
	void eachEndingIsToldInAnEventOfItsOwn(String event, Consumer<Webhooks> ending) {
		ending.accept(webhooks);

		// The message is the gate's request, the same on every attempt; the body has nothing else of the approval
		assertThat(sent).containsExactly(new Sent(TARGET.url(), TARGET.secret(), REQUEST.value().toString(),
				"{\"event\":\"" + event + "\",\"requestId\":\"5f9c1d6e-0e0b-4f0e-8d33-6d7a7d6f3c11\","
						+ "\"type\":\"price-change\",\"id\":\"p-42\",\"occurredAt\":\"2026-11-04T10:15:30.123456Z\"}"));
	}

	@Test
	void everyListenerRunsAfterTheCommitOnAThreadOfItsOwnAndHoldsNoTransaction() {
		List<Method> listeners = Arrays.stream(Webhooks.class.getDeclaredMethods())
			.filter(method -> method.getName().equals("on"))
			.toList();

		List<Class<?>> events = listeners.stream().<Class<?>>map(listener -> listener.getParameterTypes()[0]).toList();
		assertThat(events).containsExactlyInAnyOrder(ApprovalGranted.class, ApprovalRejected.class,
				ApprovalExpired.class, ApprovalCancelled.class);
		assertThat(listeners).allSatisfy(listener -> {
			assertThat(AnnotatedElementUtils.hasAnnotation(listener, Async.class)).isTrue();
			assertThat(AnnotatedElementUtils.hasAnnotation(listener, TransactionalEventListener.class)).isTrue();
			// An @ApplicationModuleListener has one: it stays open while the receiver answers
			assertThat(AnnotatedElementUtils.hasAnnotation(listener, Transactional.class)).isFalse();
		});
	}

	@Test
	void aRequestOfNoSystemWithAWebhookIsToldToNobody() {
		SubjectRef order = SubjectRef.of("trade-order", "42");

		webhooks.on(new ApprovalGranted(REQUEST, order, null, null, AT));
		webhooks.on(new ApprovalRejected(REQUEST, order, null, null, AT));
		webhooks.on(new ApprovalExpired(REQUEST, order, AT));
		webhooks.on(new ApprovalCancelled(REQUEST, order, UserId.random(), AT));

		assertThat(sent).isEmpty();
	}

	@Test
	void aFailedDeliveryIsNotHeldBack() {
		refusal = new WebhookFailed("Webhook " + REQUEST.value() + " was answered with 503");

		// It reaches the event publication registry, which keeps the event until a delivery succeeds
		assertThatThrownBy(() -> webhooks.on(new ApprovalGranted(REQUEST, SUBJECT, null, null, AT)))
			.isSameAs(refusal);
	}
}

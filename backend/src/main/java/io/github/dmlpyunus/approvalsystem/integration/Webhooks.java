package io.github.dmlpyunus.approvalsystem.integration;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalCancelled;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalExpired;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalGranted;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRejected;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;

/**
 * Tells a connected system how its request ended. When a request filed under the code of a system with a webhook
 * address is approved, rejected, expired or cancelled, the outcome is POSTed there, signed with the system's secret.
 * Requests about other subjects are ignored.
 * <p>
 * The body is for the system and the person it asked for: it says what happened to which request, never why, who
 * decided, how many approvals it took or at what level. The message's id is the gate's request id on every attempt,
 * so a receiver can tell a message it has seen.
 * <p>
 * A delivery that fails throws {@link WebhookFailed} out of the listener. That leaves the event publication
 * incomplete, and {@code EventResubmission} hands the event over again later, at growing intervals, until the receiver
 * answers with a 2xx status.
 * <p>
 * The listeners are {@code @Async @TransactionalEventListener}, not {@code @ApplicationModuleListener}: that would keep
 * a database transaction open while the receiver answers. The system is looked up in a short transaction of its own
 * and the call is made outside any. Every delivery runs on a virtual thread of its own, see spring.threads.virtual in
 * application.yml, so a receiver that hangs holds up only its own delivery.
 * <p>
 * The address and the secret are looked up each time a delivery is tried, not when the event was published: a delivery
 * that is handed over again after an admin changed the address or gave the system a new key goes to the new address and
 * is signed with the new secret.
 */
@Component
class Webhooks {

	/** The events a webhook carries. */
	private enum Event {
		APPROVED, REJECTED, EXPIRED, CANCELLED
	}

	/** The body of a webhook: {@code id} is the system's own id of the request, {@code type} the system's code. */
	private record Outcome(Event event, String requestId, String type, String id, Instant occurredAt) {
	}

	private final ConnectedSystems systems;
	private final WebhookSender sender;

	Webhooks(ConnectedSystems systems, WebhookSender sender) {
		this.systems = systems;
		this.sender = sender;
	}

	@Async
	@TransactionalEventListener
	void on(ApprovalGranted event) {
		tell(Event.APPROVED, event.requestId(), event.subject(), event.occurredAt());
	}

	@Async
	@TransactionalEventListener
	void on(ApprovalRejected event) {
		tell(Event.REJECTED, event.requestId(), event.subject(), event.occurredAt());
	}

	@Async
	@TransactionalEventListener
	void on(ApprovalExpired event) {
		tell(Event.EXPIRED, event.requestId(), event.subject(), event.occurredAt());
	}

	@Async
	@TransactionalEventListener
	void on(ApprovalCancelled event) {
		tell(Event.CANCELLED, event.requestId(), event.subject(), event.occurredAt());
	}

	private void tell(Event event, RequestId request, SubjectRef subject, Instant occurredAt) {
		systems.webhookOf(subject.type()).ifPresent(target -> {
			String messageId = request.value().toString();
			String body = JsonMapper.shared()
				.writeValueAsString(new Outcome(event, messageId, subject.type(), subject.id(), occurredAt));
			sender.send(target.url(), target.secret(), messageId, body);
		});
	}
}

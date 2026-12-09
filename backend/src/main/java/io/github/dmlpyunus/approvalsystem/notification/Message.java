package io.github.dmlpyunus.approvalsystem.notification;

import io.github.dmlpyunus.approvalsystem.audit.AuditAction;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * What one person is told by one channel: the facts, and where the message is on its way. The text is not kept, it is
 * written when the message is sent, in the language of the installation, and when a test box shows it, in the
 * language of the screen. The recipient's name and address are what they were when the message was planned.
 * <p>
 * The facts are a request's, its type, title and deadline, or, for the alert of an admin's change
 * ({@link MessageKind#ADMIN_ACTION}), which is about no request, who made the change, which change it was and what it
 * was made to. A message has the one or the other, as its kind says, and the table refuses it otherwise.
 * <p>
 * It is written once, by {@link MessagePlanner}, through {@link MessageRepository#addIfNew}. {@link MessageDelivery}
 * records how sending went ({@code attempts}, {@code next_attempt_at}, {@code sent_at}, {@code last_error}). Whether
 * the recipient read it ({@code read_at}) is recorded by {@link MessageRepository} for the test boxes, which show the
 * message.
 */
@Entity
@Table(name = "notification_message")
class Message {

	@Id
	private UUID id;

	private String eventKey;

	@Enumerated(EnumType.STRING)
	private MessageKind kind;

	@Enumerated(EnumType.STRING)
	private Channel channel;

	private UUID recipientId;

	private String recipientName;

	private String address;

	private UUID requestId;

	private String requestType;

	private String requestTitle;

	private Instant deadline;

	private String actorName;

	@Enumerated(EnumType.STRING)
	private AuditAction action;

	private String targetType;

	private String targetName;

	private Instant createdAt;

	@Enumerated(EnumType.STRING)
	private Delivery delivery;

	private int attempts;

	private Instant nextAttemptAt;

	private Instant giveUpAt;

	@SuppressWarnings("unused") // written by MessageRepository.sent, kept in the row for the record
	private Instant sentAt;

	@SuppressWarnings("unused") // written by MessageRepository on a failed attempt, kept in the row for the record
	private String lastError;

	private Instant readAt;

	protected Message() {
		// for JPA
	}

	/** A message about a request: every kind but {@link MessageKind#ADMIN_ACTION}. */
	Message(String eventKey, MessageKind kind, Channel channel, UUID recipientId, String recipientName, String address,
			UUID requestId, String requestType, String requestTitle, Instant deadline, Instant createdAt,
			Delivery delivery, Instant giveUpAt) {
		this(eventKey, kind, channel, recipientId, recipientName, address, createdAt, delivery, giveUpAt);
		this.requestId = requestId;
		this.requestType = requestType;
		this.requestTitle = requestTitle;
		this.deadline = deadline;
	}

	private Message(String eventKey, MessageKind kind, Channel channel, UUID recipientId, String recipientName,
			String address, Instant createdAt, Delivery delivery, Instant giveUpAt) {
		this.id = UUID.randomUUID();
		this.eventKey = eventKey;
		this.kind = kind;
		this.channel = channel;
		this.recipientId = recipientId;
		this.recipientName = recipientName;
		this.address = address;
		this.createdAt = createdAt;
		this.delivery = delivery;
		// a message that waits is due at once; one with no sender is never tried
		this.nextAttemptAt = delivery == Delivery.WAITING ? createdAt : null;
		this.giveUpAt = giveUpAt;
	}

	/**
	 * The alert of an admin's change to another admin: who made it ({@code actorName}), which change it was, and what it
	 * was made to, by its kind, {@code user}, {@code system} or {@code level}, and by the name the text gives it: a
	 * user's or a system's name, a level's number. It is about no request.
	 */
	static Message adminChange(String eventKey, Channel channel, UUID recipientId, String recipientName, String address,
			String actorName, AuditAction action, String targetType, String targetName, Instant createdAt,
			Delivery delivery, Instant giveUpAt) {
		Message message = new Message(eventKey, MessageKind.ADMIN_ACTION, channel, recipientId, recipientName, address,
				createdAt, delivery, giveUpAt);
		message.actorName = actorName;
		message.action = action;
		message.targetType = targetType;
		message.targetName = targetName;
		return message;
	}

	UUID id() {
		return id;
	}

	String eventKey() {
		return eventKey;
	}

	MessageKind kind() {
		return kind;
	}

	Channel channel() {
		return channel;
	}

	UUID recipientId() {
		return recipientId;
	}

	String recipientName() {
		return recipientName;
	}

	String address() {
		return address;
	}

	UUID requestId() {
		return requestId;
	}

	String requestType() {
		return requestType;
	}

	String requestTitle() {
		return requestTitle;
	}

	Instant deadline() {
		return deadline;
	}

	/** The name of the admin who made the change; null for a message about a request. */
	String actorName() {
		return actorName;
	}

	/** Which change the admin made; null for a message about a request. */
	AuditAction action() {
		return action;
	}

	/** What kind of thing the change was made to, {@code user}, {@code system} or {@code level}; null for a request's. */
	String targetType() {
		return targetType;
	}

	/** What the change was made to, as the text names it; null for a message about a request. */
	String targetName() {
		return targetName;
	}

	Instant createdAt() {
		return createdAt;
	}

	Delivery delivery() {
		return delivery;
	}

	Instant nextAttemptAt() {
		return nextAttemptAt;
	}

	Instant giveUpAt() {
		return giveUpAt;
	}

	/** When the recipient read the message in a test box, or null while they have not. */
	Instant readAt() {
		return readAt;
	}

	/** How often the message was handed to a sender, the try under way included. */
	int attempts() {
		return attempts;
	}

	/**
	 * Takes the message for a try: one attempt more, and nobody else tries it before {@code leasedUntil}, by when the
	 * try has an outcome or is taken as lost.
	 */
	void claim(Instant leasedUntil) {
		attempts++;
		nextAttemptAt = leasedUntil;
	}
}

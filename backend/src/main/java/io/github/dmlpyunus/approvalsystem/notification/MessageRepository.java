package io.github.dmlpyunus.approvalsystem.notification;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.time.Instant;
import java.util.UUID;

interface MessageRepository extends Repository<Message, UUID> {

	/**
	 * Writes the message unless the person has one for this event and channel already, and tells whether it did. An
	 * event that is handed over again, or two that are at the same moment, add one message between them: the database
	 * lets one insert through, and the other does nothing instead of failing on the key.
	 */
	default boolean addIfNew(Message message) {
		return insertIfNew(message.id(), message.eventKey(), message.kind().name(), message.channel().name(),
				message.recipientId(), message.recipientName(), message.address(), message.requestId(),
				message.requestType(), message.requestTitle(), message.deadline(), message.createdAt(),
				message.delivery().name(), message.nextAttemptAt(), message.giveUpAt()) == 1;
	}

	/** The insert of {@link #addIfNew}: 1, or 0 where the message was there. */
	@Modifying
	@Query(value = """
			INSERT INTO notification_message (id, event_key, kind, channel, recipient_id, recipient_name, address,
				request_id, request_type, request_title, deadline, created_at, delivery, next_attempt_at, give_up_at)
			VALUES (:id, :eventKey, :kind, :channel, :recipientId, :recipientName, :address,
				:requestId, :requestType, :requestTitle, :deadline, :createdAt, :delivery, :nextAttemptAt, :giveUpAt)
			ON CONFLICT (event_key, recipient_id, channel) DO NOTHING""", nativeQuery = true)
	int insertIfNew(UUID id, String eventKey, String kind, String channel, UUID recipientId, String recipientName,
			String address, UUID requestId, String requestType, String requestTitle, Instant deadline, Instant createdAt,
			String delivery, Instant nextAttemptAt, Instant giveUpAt);
}

package io.github.dmlpyunus.approvalsystem.notification;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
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
				message.requestType(), message.requestTitle(), message.deadline(), message.actorName(),
				message.action() == null ? null : message.action().name(), message.targetType(), message.targetName(),
				message.createdAt(), message.delivery().name(), message.nextAttemptAt(), message.giveUpAt()) == 1;
	}

	/** The insert of {@link #addIfNew}: 1, or 0 where the message was there. */
	@Modifying
	@Query(value = """
			INSERT INTO notification_message (id, event_key, kind, channel, recipient_id, recipient_name, address,
				request_id, request_type, request_title, deadline, actor_name, action, target_type, target_name,
				created_at, delivery, next_attempt_at, give_up_at)
			VALUES (:id, :eventKey, :kind, :channel, :recipientId, :recipientName, :address,
				:requestId, :requestType, :requestTitle, :deadline, :actorName, :action, :targetType, :targetName,
				:createdAt, :delivery, :nextAttemptAt, :giveUpAt)
			ON CONFLICT (event_key, recipient_id, channel) DO NOTHING""", nativeQuery = true)
	int insertIfNew(UUID id, String eventKey, String kind, String channel, UUID recipientId, String recipientName,
			String address, UUID requestId, String requestType, String requestTitle, Instant deadline, String actorName,
			String action, String targetType, String targetName, Instant createdAt, String delivery,
			Instant nextAttemptAt, Instant giveUpAt);

	/**
	 * Takes up to {@code limit} of the messages of {@code channel} that wait and are due at {@code now}, the oldest
	 * first, for a try: each has one attempt more, and is not due again before {@code leasedUntil}, so that no other run
	 * takes it meanwhile. A message that another run is taking at this moment is left to it. The try itself is made
	 * after the commit, and its outcome is recorded by one of the methods below.
	 */
	@Transactional
	default List<Message> claim(Channel channel, Instant now, Instant leasedUntil, int limit) {
		List<Message> due = lockDue(channel.name(), now, limit);
		due.forEach(message -> message.claim(leasedUntil));
		return due;
	}

	/** The select of {@link #claim}, which locks what it finds and passes over what is locked. */
	@Query(value = """
			SELECT * FROM notification_message
			WHERE delivery = 'WAITING' AND channel = :channel AND next_attempt_at <= :now
			ORDER BY created_at, id
			LIMIT :limit
			FOR UPDATE SKIP LOCKED""", nativeQuery = true)
	List<Message> lockDue(String channel, Instant now, int limit);

	/**
	 * Records that the message was sent: it is never tried again. A send counts whatever another try recorded
	 * meanwhile, as the message has gone.
	 */
	@Transactional
	@Modifying
	@Query(value = """
			UPDATE notification_message SET delivery = 'SENT', sent_at = :sentAt, next_attempt_at = NULL
			WHERE id = :id""", nativeQuery = true)
	int sent(UUID id, Instant sentAt);

	/**
	 * Records that try {@code attempt} failed with {@code error}, and that the message is due again at
	 * {@code nextAttemptAt}. Nothing changes when a later try has taken the message meanwhile, or it no longer waits.
	 */
	@Transactional
	@Modifying
	@Query(value = """
			UPDATE notification_message SET next_attempt_at = :nextAttemptAt, last_error = :error
			WHERE id = :id AND delivery = 'WAITING' AND attempts = :attempt""", nativeQuery = true)
	int failed(UUID id, int attempt, String error, Instant nextAttemptAt);

	/**
	 * Records that try {@code attempt} failed with {@code error}, and that no other is made: the message would be of no
	 * use by the next one. Nothing changes when a later try has taken the message meanwhile, or it no longer waits.
	 */
	@Transactional
	@Modifying
	@Query(value = """
			UPDATE notification_message SET delivery = 'FAILED', next_attempt_at = NULL, last_error = :error
			WHERE id = :id AND delivery = 'WAITING' AND attempts = :attempt""", nativeQuery = true)
	int givenUp(UUID id, int attempt, String error);

	/**
	 * Records that the message is not sent, as it is of no use any more. Nothing changes when a later try has taken the
	 * message meanwhile, or it no longer waits.
	 */
	@Transactional
	@Modifying
	@Query(value = """
			UPDATE notification_message SET delivery = 'DROPPED', next_attempt_at = NULL
			WHERE id = :id AND delivery = 'WAITING' AND attempts = :attempt""", nativeQuery = true)
	int dropped(UUID id, int attempt);

	/**
	 * The newest {@code limit} messages of {@code channel} that were written for {@code recipient}, the newest first,
	 * whatever became of their delivery: a test box shows what would be sent.
	 */
	@Query(value = """
			SELECT * FROM notification_message
			WHERE recipient_id = :recipient AND channel = :channel
			ORDER BY created_at DESC, id DESC
			LIMIT :limit""", nativeQuery = true)
	List<Message> inbox(UUID recipient, String channel, int limit);

	/**
	 * How many of the newest {@code limit} messages of {@code channel} that were written for {@code recipient}, the ones
	 * {@link #inbox} lists, they have not read. An older one is not counted: no box shows it, so nobody could read it.
	 */
	@Query(value = """
			SELECT count(*) FROM (
				SELECT read_at FROM notification_message
				WHERE recipient_id = :recipient AND channel = :channel
				ORDER BY created_at DESC, id DESC
				LIMIT :limit) newest
			WHERE read_at IS NULL""", nativeQuery = true)
	int unread(UUID recipient, String channel, int limit);

	/**
	 * Marks the e-mail {@code id} of {@code recipient} read at {@code at}, unless it was read before, and tells whether
	 * the person has such an e-mail: 1 for theirs, read now or earlier, and 0 for one that is another's, one that is a
	 * text, and one that is not there.
	 */
	@Transactional
	@Modifying
	@Query(value = """
			UPDATE notification_message SET read_at = COALESCE(read_at, :at)
			WHERE id = :id AND recipient_id = :recipient AND channel = 'EMAIL'""", nativeQuery = true)
	int markEmailRead(UUID id, UUID recipient, Instant at);

	/** Marks every text of {@code recipient} that is unread as read at {@code at}. */
	@Transactional
	@Modifying
	@Query(value = """
			UPDATE notification_message SET read_at = :at
			WHERE recipient_id = :recipient AND channel = 'SMS' AND read_at IS NULL""", nativeQuery = true)
	int markTextsRead(UUID recipient, Instant at);

	/**
	 * Deletes the messages that are settled, that is, not waiting for a sender any more, and were written before
	 * {@code before}, and tells how many it deleted. A message that waits stays, however old: it is still to be sent.
	 */
	@Transactional
	@Modifying
	@Query(value = "DELETE FROM notification_message WHERE delivery <> 'WAITING' AND created_at < :before",
			nativeQuery = true)
	int deleteSettledBefore(Instant before);
}

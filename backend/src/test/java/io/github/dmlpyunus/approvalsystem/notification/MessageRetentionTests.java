package io.github.dmlpyunus.approvalsystem.notification;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The job that deletes old messages, run by hand: the job is off in the tests, as the database is shared, and this one turns it on. The
 * messages are written for a person of their own, so that no other test sees them.
 */
@SpringBootTest(properties = "app.notifications.retention-job.enabled=true")
@Import(TestcontainersConfiguration.class)
class MessageRetentionTests {

	@Autowired MessageRetention retention;
	@Autowired MessageRepository messages;
	@Autowired NotificationSettings settings;
	@Autowired TransactionTemplate transactions;
	@Autowired Clock clock;

	@Test
	void onlySettledMessagesOlderThanTheRetentionAreDeleted() {
		UUID person = UUID.randomUUID();
		Instant now = clock.instant();
		Duration kept = settings.retentionPeriod();
		Instant old = now.minus(kept).minus(Duration.ofDays(1));
		Instant recent = now.minus(kept).plus(Duration.ofDays(1));
		transactions.executeWithoutResult(status -> {
			for (Delivery delivery : Delivery.values()) {
				add(person, delivery, "old", old);
				add(person, delivery, "recent", recent);
			}
		});

		int deleted = retention.deleteOld();

		assertThat(deleted).isGreaterThanOrEqualTo(Delivery.values().length - 1);
		List<String> left = messages.inbox(person, Channel.EMAIL.name(), 100).stream()
			.map(Message::requestTitle).sorted().toList();
		List<String> expected = new ArrayList<>();
		for (Delivery delivery : Delivery.values()) {
			expected.add("recent " + delivery);
		}
		// an old message that still waits for its sender is never deleted, however old
		expected.add("old " + Delivery.WAITING);
		assertThat(left).containsExactlyInAnyOrderElementsOf(expected);
		assertThat(messages.unread(person, Channel.EMAIL.name(), 100)).isEqualTo(expected.size());
	}

	@Test
	void aSecondRunDeletesNothingMore() {
		UUID person = UUID.randomUUID();
		Instant old = clock.instant().minus(settings.retentionPeriod()).minus(Duration.ofDays(1));
		transactions.executeWithoutResult(status -> add(person, Delivery.SENT, "old", old));
		retention.deleteOld();

		retention.deleteOld();

		assertThat(messages.inbox(person, Channel.EMAIL.name(), 10)).isEmpty();
	}

	private void add(UUID person, Delivery delivery, String age, Instant createdAt) {
		UUID request = UUID.randomUUID();
		messages.addIfNew(new Message(request + "/" + delivery, MessageKind.NEW_REQUEST, Channel.EMAIL, person,
				"Saklama Kişisi", "retention@example.com", request, "announcement", age + " " + delivery,
				createdAt.plus(Duration.ofMinutes(15)), createdAt, delivery, createdAt.plus(Duration.ofMinutes(15))));
	}
}

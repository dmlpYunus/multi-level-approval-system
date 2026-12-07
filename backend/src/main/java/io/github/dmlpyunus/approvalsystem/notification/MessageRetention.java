package io.github.dmlpyunus.approvalsystem.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;

/**
 * Deletes the messages that were written longer ago than {@code NOTIFICATION_RETENTION}, so that the table does not
 * grow for ever. A message that still waits for its sender is never deleted, however old: it is not settled. Safe to
 * run on several instances at once, as a message is deleted once.
 */
@Component
@EnableScheduling
@ConditionalOnBooleanProperty(name = "app.notifications.retention-job.enabled", matchIfMissing = true)
class MessageRetention {

	private static final Logger log = LoggerFactory.getLogger(MessageRetention.class);

	private final MessageRepository messages;
	private final NotificationSettings settings;
	private final Clock clock;

	MessageRetention(MessageRepository messages, NotificationSettings settings, Clock clock) {
		this.messages = messages;
		this.settings = settings;
		this.clock = clock;
	}

	/** Deletes the settled messages that are older than the retention, and returns how many it deleted. */
	@Scheduled(fixedDelayString = "${app.notifications.retention-check-interval:1h}")
	int deleteOld() {
		Instant before = clock.instant().minus(settings.retentionPeriod());
		int deleted = messages.deleteSettledBefore(before);
		if (deleted > 0) {
			log.info("Deleted {} notification message(s) written before {}", deleted, before);
		}
		return deleted;
	}
}

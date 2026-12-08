package io.github.dmlpyunus.approvalsystem.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalReminderDue;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalReminderDue.Reminder;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalServiceTests.InMemoryDirectory;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalServiceTests.InMemoryPolicies;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalServiceTests.MutableClock;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule.Count;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Nobody has to call remindDue(): pending requests are reminded on their own at half and at 90% of their time.
 * The clock stays in a year no other test uses, since this context, and its job, outlives the test.
 */
@ApplicationModuleTest
@Import({ TestcontainersConfiguration.class, ApprovalServiceTests.Fixtures.class, ReminderJobTests.Heard.class })
@TestPropertySource(properties = { "app.approval.reminder-job.enabled=true",
		"app.approval.reminder-check-interval=200ms" })
class ReminderJobTests {

	static final Duration PATIENCE = Duration.ofSeconds(30);

	@Autowired ApprovalService approvals;
	@Autowired MutableClock clock;
	@Autowired InMemoryDirectory directory;
	@Autowired InMemoryPolicies policies;
	@Autowired Heard heard;

	@Test
	void pendingRequestsAreRemindedOnTheirOwn() {
		clock.set(Instant.parse("2031-03-01T10:00:00Z"));
		Set<UserId> approvers = Set.of(UserId.random(), UserId.random());
		directory.set(1, approvers);
		policies.set(1, new ApprovalPolicy(new Count(2), Duration.ofMinutes(10), false, true));
		RequestId id = approvals.submit(SubjectRef.of("trade-order", "7"), 1, UserId.random(), "Test request");

		clock.advance(Duration.ofMinutes(5));

		await().atMost(PATIENCE).untilAsserted(() -> assertThat(heard.about(id)).hasSize(1));
		assertThat(heard.about(id)).singleElement().satisfies(reminder -> {
			assertThat(reminder.reminder()).isEqualTo(Reminder.FIRST);
			assertThat(reminder.awaiting()).containsExactlyInAnyOrderElementsOf(approvers);
		});

		clock.advance(Duration.ofMinutes(4));

		await().atMost(PATIENCE).untilAsserted(() -> assertThat(heard.about(id)).hasSize(2));
		assertThat(heard.about(id)).extracting(ApprovalReminderDue::reminder)
			.containsExactly(Reminder.FIRST, Reminder.SECOND);

		// the job goes on checking every 200 ms: neither reminder comes again
		await().during(Duration.ofSeconds(1)).atMost(PATIENCE)
			.untilAsserted(() -> assertThat(heard.about(id)).hasSize(2));
	}

	/** What the engine published, as another module would hear it. */
	@TestConfiguration(proxyBeanMethods = false)
	static class Heard {

		private final List<ApprovalReminderDue> reminders = new CopyOnWriteArrayList<>();

		@EventListener
		void on(ApprovalReminderDue event) {
			reminders.add(event);
		}

		List<ApprovalReminderDue> about(RequestId id) {
			return reminders.stream().filter(reminder -> reminder.requestId().equals(id)).toList();
		}
	}
}

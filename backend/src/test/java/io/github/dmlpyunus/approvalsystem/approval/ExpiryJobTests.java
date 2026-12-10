package io.github.dmlpyunus.approvalsystem.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalServiceTests.InMemoryDirectory;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalServiceTests.InMemoryPolicies;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalServiceTests.MutableClock;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule.Count;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;

/**
 * Nobody has to call expireDue(): pending requests expire on their own once the deadline passes.
 * The clock stays in a year before every other test's, since this context, its job and its clock outlive the test,
 * and the database is shared: the job would expire any pending request of another test whose deadline lies before it.
 */
@ApplicationModuleTest
@Import({ TestcontainersConfiguration.class, ApprovalServiceTests.Fixtures.class })
@TestPropertySource(properties = { "app.approval.expiry-job.enabled=true", "app.approval.expiry-check-interval=200ms" })
class ExpiryJobTests {

	@Autowired ApprovalService approvals;
	@Autowired MutableClock clock;
	@Autowired InMemoryDirectory directory;
	@Autowired InMemoryPolicies policies;

	@Test
	void pendingRequestsExpireOnTheirOwn() {
		clock.set(Instant.parse("1960-01-01T10:00:00Z"));
		directory.set(1, Set.of(UserId.random()));
		policies.set(1, new ApprovalPolicy(new Count(1), Duration.ofMinutes(10), false, false));
		RequestId id = approvals.submit(SubjectRef.of("trade-order", "7"), 1, UserId.random(), "Test request");

		clock.advance(Duration.ofMinutes(10));

		await().atMost(Duration.ofSeconds(30))
			.untilAsserted(() -> assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.EXPIRED));
	}
}

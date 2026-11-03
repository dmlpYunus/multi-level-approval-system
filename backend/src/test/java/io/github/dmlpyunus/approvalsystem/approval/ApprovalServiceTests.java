package io.github.dmlpyunus.approvalsystem.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalExpired;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalGranted;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRequested;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule.Count;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.AssertablePublishedEvents;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * The engine against a real PostgreSQL. Policies and approvers come from in-memory stand-ins,
 * because the modules that own them are not part of this test.
 */
@ApplicationModuleTest
@Import({ TestcontainersConfiguration.class, ApprovalServiceTests.Fixtures.class })
class ApprovalServiceTests {

	static final SubjectRef ORDER = SubjectRef.of("trade-order", "42");
	static final String TITLE = "Test request";

	@Autowired ApprovalService approvals;
	@Autowired ApprovalRequestRepository repository;
	@Autowired TransactionTemplate tx;
	@Autowired MutableClock clock;
	@Autowired InMemoryDirectory directory;
	@Autowired InMemoryPolicies policies;

	final UserId requester = UserId.random();
	List<UserId> approvers;

	@BeforeEach
	void setUp() {
		clock.set(Instant.parse("2026-01-01T10:00:00Z"));
		approvers = IntStream.range(0, 4).mapToObj(i -> UserId.random()).toList();
		directory.set(3, Set.copyOf(approvers));
		policies.set(3, new ApprovalPolicy(new Count(2), Duration.ofMinutes(30), false, false));
	}

	@Test
	void submissionUsesTheLevelsPolicyAndApprovers(AssertablePublishedEvents events) {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);

		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
		assertThat(events).contains(ApprovalRequested.class)
				.matching(ApprovalRequested::requestId, id)
				.matching(e -> e.eligibleApprovers().equals(Set.copyOf(approvers)))
				.matching(e -> e.quorum().required() == 2)
				.matching(ApprovalRequested::deadline, Instant.parse("2026-01-01T10:30:00Z"));
	}

	@Test
	void decisionsArePersistedAcrossTransactions(AssertablePublishedEvents events) {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);

		approvals.approve(id, approvers.get(0));
		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);

		approvals.approve(id, approvers.get(1));
		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.APPROVED);
		assertThat(events).contains(ApprovalGranted.class).matching(ApprovalGranted::requestId, id);
	}

	@Test
	void eligibleApproversAreKnownForTheLifeOfTheRequest() {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);
		approvals.approve(id, approvers.get(0));
		approvals.approve(id, approvers.get(1));

		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.APPROVED);
		assertThat(approvals.eligibleApprovers(id)).containsExactlyInAnyOrderElementsOf(approvers);
	}

	@Test
	void ruleViolationsReachTheCaller() {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);
		approvals.approve(id, approvers.get(0));

		assertThatThrownBy(() -> approvals.approve(id, approvers.get(0)))
				.isInstanceOfSatisfying(ApprovalRuleViolation.class,
						e -> assertThat(e.violation()).isEqualTo(ApprovalRuleViolation.Violation.ALREADY_DECIDED));
	}

	@Test
	void pendingListShowsWhatTheApproverStillHasToDecide() {
		RequestId decided = approvals.submit(ORDER, 3, requester, TITLE);
		RequestId later = approvals.submit(SubjectRef.of("trade-order", "43"), 3, requester, TITLE);
		clock.advance(Duration.ofMinutes(-5));
		RequestId sooner = approvals.submit(SubjectRef.of("trade-order", "44"), 3, requester, TITLE);
		clock.advance(Duration.ofMinutes(5));
		approvals.approve(decided, approvers.get(0));

		assertThat(approvals.pendingFor(approvers.get(0)))
			.extracting(ApprovalView::id)
			.containsSubsequence(sooner.value(), later.value())
			.doesNotContain(decided.value());
		assertThat(approvals.pendingFor(UserId.random())).isEmpty();
	}

	@Test
	void requestedByListsPendingFirstThenTheLatestSettled() {
		// not the shared field: the requests of the other tests would be listed too
		UserId owner = UserId.random();
		policies.set(1, new ApprovalPolicy(new Count(1), Duration.ofHours(1), false, false));
		// level 3 times out in 30 minutes and level 1 in an hour, so the later submission has the closer deadline
		RequestId level1 = approvals.submit(SubjectRef.of("trade-order", "50"), 1, owner, TITLE);
		RequestId level3 = approvals.submit(SubjectRef.of("trade-order", "51"), 3, owner, TITLE);
		List<UUID> cancelled = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			clock.advance(Duration.ofMinutes(1));
			RequestId id = approvals.submit(SubjectRef.of("trade-order", "6" + i), 3, owner, TITLE);
			approvals.cancel(id, owner);
			cancelled.add(id.value());
		}

		List<ApprovalView> listed = approvals.requestedBy(owner, 10);

		List<UUID> expected = new ArrayList<>(List.of(level3.value(), level1.value()));
		expected.addAll(cancelled.reversed().subList(0, 10));
		assertThat(listed).extracting(ApprovalView::id).containsExactlyElementsOf(expected);
		assertThat(listed).extracting(ApprovalView::id).doesNotContain(cancelled.get(0), cancelled.get(1));
		assertThat(listed).extracting(ApprovalView::votes).containsOnlyNulls();
		assertThat(approvals.requestedBy(owner, 0)).extracting(ApprovalView::id)
			.containsExactly(level3.value(), level1.value());
	}

	@Test
	void viewShowsTheProgressOfARequest() {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);
		approvals.reject(id, approvers.get(1));

		ApprovalView view = approvals.view(id);

		assertThat(view.requiredApprovals()).isEqualTo(2);
		assertThat(view.eligibleApprovers()).isEqualTo(4);
		assertThat(view.approvals()).isZero();
		assertThat(view.rejections()).isEqualTo(1);
		assertThat(view.subject()).isEqualTo(ORDER);
	}

	@Test
	void theViewCarriesTheTitleAndDetails() {
		RequestId id = approvals.submit(ORDER, 3, requester, "Kulaklık indirimi",
				List.of(new Detail("İndirim", "%20")));

		ApprovalView view = approvals.view(id);

		assertThat(view.title()).isEqualTo("Kulaklık indirimi");
		assertThat(view.details()).containsExactly(new Detail("İndirim", "%20"));
	}

	@Test
	void aRequesterFindsTheirOwnRequestOnlyAsAnAdmin() {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);

		assertThatThrownBy(() -> approvals.view(id, requester, false)).isInstanceOf(UnknownApprovalRequest.class);
		assertThat(approvals.view(id, requester, true).id()).isEqualTo(id.value());
		assertThat(approvals.view(id, approvers.get(0), false).id()).isEqualTo(id.value());
	}

	@Test
	void definesOnlyTheLevelsWithAPolicy() {
		policies.set(5, new ApprovalPolicy(new Count(2), Duration.ofHours(1), false, false));

		assertThat(approvals.definesLevel(5)).isTrue();
		assertThat(approvals.definesLevel(9)).isFalse();
	}

	@Test
	void unknownRequestsAreReported() {
		assertThatThrownBy(() -> approvals.approve(RequestId.random(), approvers.get(0)))
				.isInstanceOf(UnknownApprovalRequest.class);
	}

	@Test
	void concurrentDecisionsOnTheSameRequestCannotBothWin() {
		policies.set(3, new ApprovalPolicy(new Count(3), Duration.ofMinutes(30), false, false));
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);

		// Two approvers load the same version of the request at the same time...
		ApprovalRequest first = tx.execute(s -> repository.findById(id.value()).orElseThrow());
		ApprovalRequest second = tx.execute(s -> repository.findById(id.value()).orElseThrow());

		first.approve(approvers.get(0), clock.instant());
		second.approve(approvers.get(1), clock.instant());

		// ...only the first one to commit is accepted.
		tx.executeWithoutResult(s -> repository.save(first));
		assertThatThrownBy(() -> tx.executeWithoutResult(s -> repository.save(second)))
				.isInstanceOf(ObjectOptimisticLockingFailureException.class);
	}

	@Test
	void expiresOnlyRequestsPastTheirDeadline(AssertablePublishedEvents events) {
		RequestId early = approvals.submit(ORDER, 3, requester, TITLE);
		clock.advance(Duration.ofMinutes(20));
		RequestId late = approvals.submit(SubjectRef.of("trade-order", "43"), 3, requester, TITLE);

		clock.advance(Duration.ofMinutes(10)); // early's deadline, 20 minutes before late's

		// Requests left over from other tests may expire too, so only these two are checked
		assertThat(approvals.expireDue()).contains(early).doesNotContain(late);
		assertThat(approvals.statusOf(early)).isEqualTo(ApprovalStatus.EXPIRED);
		assertThat(approvals.statusOf(late)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
		assertThat(events).contains(ApprovalExpired.class).matching(ApprovalExpired::requestId, early);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class Fixtures {

		@Bean
		@Primary
		MutableClock mutableClock() {
			return new MutableClock();
		}

		@Bean
		InMemoryDirectory inMemoryDirectory() {
			return new InMemoryDirectory();
		}

		@Bean
		InMemoryPolicies inMemoryPolicies() {
			return new InMemoryPolicies();
		}
	}

	static class MutableClock extends Clock {

		private Instant now = Instant.EPOCH;

		void set(Instant instant) {
			now = instant;
		}

		void advance(Duration duration) {
			now = now.plus(duration);
		}

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}
	}

	static class InMemoryDirectory implements ApproverDirectory {

		private final Map<Integer, Set<UserId>> byLevel = new HashMap<>();

		void set(int level, Set<UserId> approvers) {
			byLevel.put(level, approvers);
		}

		@Override
		public Set<UserId> approversAtOrAbove(int level) {
			return byLevel.entrySet().stream()
				.filter(e -> e.getKey() >= level)
				.flatMap(e -> e.getValue().stream())
				.collect(Collectors.toSet());
		}
	}

	static class InMemoryPolicies implements ApprovalPolicyProvider {

		private final Map<Integer, ApprovalPolicy> byLevel = new HashMap<>();

		void set(int level, ApprovalPolicy policy) {
			byLevel.put(level, policy);
		}

		@Override
		public ApprovalPolicy policyFor(int level) {
			ApprovalPolicy policy = byLevel.get(level);
			if (policy == null) {
				throw new IllegalArgumentException("No policy for level " + level);
			}
			return policy;
		}
	}
}

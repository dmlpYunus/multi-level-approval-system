package io.github.dmlpyunus.approvalsystem.approval;

import static io.github.dmlpyunus.approvalsystem.LockWaits.awaitAWaiterBehindThisTransaction;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalExpired;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalGranted;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalReminderDue;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalReminderDue.Reminder;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRequested;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalRuleViolation.Violation;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule.Count;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.hibernate.Session;
import org.hibernate.SessionEventListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.modulith.test.AssertablePublishedEvents;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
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
	@Autowired JdbcTemplate jdbc;
	@Autowired EntityManager entityManager;
	@Autowired MutableClock clock;
	@Autowired InMemoryDirectory directory;
	@Autowired InMemoryPolicies policies;
	@Autowired StubCodes codes;
	@Autowired WhileExpiring whileExpiring;

	/**
	 * After every deadline this class gives, and before every one that is due in the real now: what a test leaves pending
	 * is expired as of this moment, see {@link #expireWhatIsLeftPending}.
	 */
	static final Instant LEFT_BEHIND = Instant.parse("2026-06-01T00:00:00Z");

	final UserId requester = UserId.random();
	List<UserId> approvers;

	@BeforeEach
	void setUp() {
		clock.set(Instant.parse("2026-01-01T10:00:00Z"));
		approvers = IntStream.range(0, 4).mapToObj(i -> UserId.random()).toList();
		directory.set(3, Set.copyOf(approvers));
		policies.set(3, new ApprovalPolicy(new Count(2), Duration.ofMinutes(30), false, false));
		codes.reset();
	}

	/**
	 * The database is shared with the other test classes, whose requests are due in the real now, and a list of pending
	 * requests holds the 200 most urgent. A request this class leaves pending would be due in 2026, ahead of every other
	 * test's, and take one of those places for the rest of the run, so none is left: the clock is moved past every
	 * deadline this class gives, and the requests that are due then are expired.
	 */
	@AfterEach
	void expireWhatIsLeftPending() {
		clock.set(LEFT_BEHIND);
		approvals.expireDue();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM approval_request WHERE status = 'PENDING_APPROVAL' "
				+ "AND deadline < ?", Long.class, Timestamp.from(LEFT_BEHIND))).as("pending requests left behind").isZero();
	}

	@Test
	void submissionUsesTheLevelsPolicyAndApprovers(AssertablePublishedEvents events) {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);

		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
		assertThat(events).contains(ApprovalRequested.class)
				.matchingValue(ApprovalRequested::requestId, id)
				.matching(e -> e.eligibleApprovers().equals(Set.copyOf(approvers)))
				.matching(e -> e.quorum().required() == 2)
				.matchingValue(ApprovalRequested::deadline, Instant.parse("2026-01-01T10:30:00Z"));
	}

	@Test
	void decisionsArePersistedAcrossTransactions(AssertablePublishedEvents events) {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);

		approvals.approve(id, approvers.get(0));
		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);

		approvals.approve(id, approvers.get(1));
		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.APPROVED);
		assertThat(events).contains(ApprovalGranted.class).matchingValue(ApprovalGranted::requestId, id);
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
	void aCodeLevelNeedsTheApproversCode() {
		UserId approver = approvers.get(0);
		RequestId id = atACodeLevel(1, approver, "482913");

		assertViolation(() -> approvals.approve(id, approver, "Fine.", null), Violation.CODE_REFUSED);
		assertViolation(() -> approvals.approve(id, approver, "Fine.", "   "), Violation.CODE_REFUSED);
		assertViolation(() -> approvals.approve(id, approver, "Fine.", "123456"), Violation.CODE_REFUSED);
		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
		assertThat(approvals.view(id).approvals()).isZero();

		approvals.approve(id, approver, "Fine.", "482913");

		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.APPROVED);
		// a missing code is not an attempt: only the codes that were given were checked
		assertThat(codes.asked()).containsExactly(approver, approver);
	}

	@Test
	void theOverloadsWithoutACodeAreRefusedAtACodeLevel() {
		UserId approver = approvers.get(0);
		RequestId id = atACodeLevel(1, approver, "482913");

		assertViolation(() -> approvals.approve(id, approver), Violation.CODE_REFUSED);
		assertViolation(() -> approvals.approve(id, approver, "Fine."), Violation.CODE_REFUSED);

		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
		assertThat(codes.asked()).isEmpty();
	}

	@Test
	void aLevelThatAsksForNoCodeAsksForNone() {
		// level 3 as setUp made it
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);

		approvals.approve(id, approvers.get(0));
		// a code that nobody asked for is not heard, so it is not used up or counted either
		approvals.approve(id, approvers.get(1), "Fine.", "123456");

		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.APPROVED);
		assertThat(codes.asked()).isEmpty();
	}

	@Test
	void rejectingNeedsNoCode() {
		// every approver has to approve, so a single rejection settles it
		policies.set(3, new ApprovalPolicy(new Count(4), Duration.ofMinutes(30), true, false));
		RequestId byApprover = approvals.submit(ORDER, 3, requester, TITLE);
		RequestId byAdmin = approvals.submit(SubjectRef.of("trade-order", "43"), 3, requester, TITLE);

		approvals.reject(byApprover, approvers.get(0));
		approvals.rejectAsAdmin(byAdmin, UserId.random(), "No longer needed");

		assertThat(approvals.statusOf(byApprover)).isEqualTo(ApprovalStatus.REJECTED);
		assertThat(approvals.statusOf(byAdmin)).isEqualTo(ApprovalStatus.REJECTED);
		assertThat(codes.asked()).isEmpty();
	}

	@Test
	void aBypassAlwaysNeedsTheAdminsCode() {
		UserId admin = UserId.random();
		codes.give(admin, "246810");
		policies.set(1, new ApprovalPolicy(new Count(1), Duration.ofHours(1), false, false));
		// level 1 asks its approvers for no code, and a bypass asks for one all the same
		RequestId id = approvals.submit(ORDER, 1, requester, TITLE);

		assertViolation(() -> approvals.bypass(id, admin, "Client called the desk", null), Violation.CODE_REFUSED);
		assertViolation(() -> approvals.bypass(id, admin, "Client called the desk", "000000"), Violation.CODE_REFUSED);
		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);

		approvals.bypass(id, admin, "Client called the desk", "246810");

		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.APPROVED);
	}

	@Test
	void aCodeThatWasUsedIsToldApartFromAWrongOne() {
		UserId approver = approvers.get(0);
		RequestId id = atACodeLevel(1, approver, "482913");
		codes.used(approver, "135790");
		UserId admin = UserId.random();
		codes.used(admin, "246810");

		assertViolation(() -> approvals.approve(id, approver, null, "135790"), Violation.CODE_USED);
		assertViolation(() -> approvals.bypass(id, admin, "Client called the desk", "246810"), Violation.CODE_USED);
		assertViolation(() -> approvals.approve(id, approver, null, "000000"), Violation.CODE_REFUSED);

		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
	}

	@Test
	void aPersonWhoseCodeEntryIsClosedIsToldSo() {
		UserId approver = approvers.get(0);
		RequestId id = atACodeLevel(1, approver, "482913");
		codes.lock(approver);

		// the right code too
		assertViolation(() -> approvals.approve(id, approver, null, "482913"), Violation.CODE_LOCKED);
		assertViolation(() -> approvals.bypass(id, approver, "Client called the desk", "482913"),
				Violation.CODE_LOCKED);

		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
	}

	@Test
	void aRequestThatDoesNotExistIsReportedBeforeAnyCodeIsChecked() {
		assertThatThrownBy(() -> approvals.approve(RequestId.random(), approvers.get(0), null, "123456"))
				.isInstanceOf(UnknownApprovalRequest.class);
		assertThatThrownBy(() -> approvals.bypass(RequestId.random(), approvers.get(0), "Client called", "123456"))
				.isInstanceOf(UnknownApprovalRequest.class);

		// no code was checked, so none was used up or counted against the person
		assertThat(codes.asked()).isEmpty();
	}

	@Test
	void aDecisionOnOnesOwnRequestIsRefusedWithoutAskingForACode() {
		policies.set(3, new ApprovalPolicy(new Count(1), Duration.ofMinutes(30), true, false));
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);
		codes.give(requester, "123456");

		// not even their right code makes it a decision: it is refused before a code is asked for, counted or used up
		assertViolation(() -> approvals.approve(id, requester, null, "123456"), Violation.OWN_REQUEST);
		assertViolation(() -> approvals.approve(id, requester), Violation.OWN_REQUEST);
		assertViolation(() -> approvals.bypass(id, requester, "Client called the desk", "123456"),
				Violation.OWN_REQUEST);
		assertThat(codes.asked()).isEmpty();
	}

	@Test
	void anAdminsOwnRequestIsNotRejectedAloneAndNoCodeIsAsked() {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);
		codes.give(requester, "123456");

		assertViolation(() -> approvals.rejectAsAdmin(id, requester, "Changed my mind"), Violation.OWN_REQUEST);
		assertThat(codes.asked()).isEmpty();
		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
	}

	@Test
	void aRequestIsNotCancelledAtOrAfterItsDeadline() {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);

		clock.advance(Duration.ofMinutes(30));
		assertViolation(() -> approvals.cancel(id, requester), Violation.DEADLINE_PASSED);
		clock.advance(Duration.ofSeconds(1));
		assertViolation(() -> approvals.cancel(id, requester), Violation.DEADLINE_PASSED);
		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
	}

	@Test
	void aDecisionOnOnesOwnRequestNeverReachesTheDecision() {
		// level 3 as setUp made it, which asks for no code: the refusal does not depend on the code
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);
		approvals.cancel(id, requester);

		// the decision itself would say that the request is closed: the engine refuses the person before it comes to that
		assertViolation(() -> approvals.approve(id, requester, null, null), Violation.OWN_REQUEST);
		assertViolation(() -> approvals.bypass(id, requester, "Client called the desk", "123456"),
				Violation.OWN_REQUEST);
	}

	/**
	 * The checks that no code can change run before the code is asked for (R40): an approver who may not decide, or has,
	 * and a request that is not pending, or is past its deadline, or a bypass without a reason, answer as they would
	 * after the code, and no code is checked, so none is used up or counted.
	 */
	@Test
	void aDecisionThatCannotBeMadeAsksForNoCode() {
		UserId approver = approvers.get(0);
		UserId another = approvers.get(1);
		UserId outsider = UserId.random();
		UserId admin = UserId.random();
		RequestId id = atACodeLevel(2, approver, "482913");
		codes.give(another, "112233");
		codes.give(outsider, "135790");
		codes.give(admin, "246810");
		approvals.approve(id, approver, null, "482913");

		assertViolation(() -> approvals.approve(id, approver, null, "482913"), Violation.ALREADY_DECIDED);
		// their own right code, and a wrong one
		assertViolation(() -> approvals.approve(id, outsider, null, "135790"), Violation.NOT_ELIGIBLE);
		assertViolation(() -> approvals.approve(id, outsider, null, "000000"), Violation.NOT_ELIGIBLE);
		assertViolation(() -> approvals.bypass(id, admin, "  ", "246810"), Violation.REASON_REQUIRED);

		RequestId rejected = approvals.submit(SubjectRef.of("trade-order", "43"), 3, requester, TITLE);
		approvals.rejectAsAdmin(rejected, UserId.random(), "No longer needed");
		assertViolation(() -> approvals.approve(rejected, another, null, "112233"), Violation.NOT_PENDING);
		assertViolation(() -> approvals.bypass(rejected, admin, "Client called the desk", "246810"),
				Violation.NOT_PENDING);

		clock.advance(Duration.ofMinutes(30));
		assertViolation(() -> approvals.approve(id, another, null, "112233"), Violation.DEADLINE_PASSED);
		assertViolation(() -> approvals.bypass(id, admin, "Client called the desk", "246810"),
				Violation.DEADLINE_PASSED);

		// only the approval that was made had its code checked
		assertThat(codes.asked()).containsExactly(approver);
	}

	/**
	 * A decision made by someone else while the code is checked: the code was right and is used up, and the approval
	 * fails by the rule it then meets. The decision loads the request again, so this is caught.
	 */
	@Test
	void aRuleViolationAfterAnAcceptedCodeReachesTheCaller() {
		UserId approver = approvers.get(0);
		RequestId id = atACodeLevel(2, approver, "482913");
		codes.whileChecking(() -> approvals.rejectAsAdmin(id, UserId.random(), "No longer needed"));

		assertViolation(() -> approvals.approve(id, approver, null, "482913"), Violation.NOT_PENDING);

		assertThat(codes.asked()).containsExactly(approver);
		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.REJECTED);
	}

	/**
	 * A decision never holds two database connections: the check, which has a transaction of its own, is made while the
	 * decision has none open.
	 */
	@Test
	void theCodeIsCheckedOutsideTheTransactionOfTheDecision() {
		UserId approver = approvers.get(0);
		UserId admin = UserId.random();
		RequestId id = atACodeLevel(2, approver, "482913");
		codes.give(admin, "246810");

		approvals.approve(id, approver, null, "482913");
		approvals.bypass(id, admin, "Client called the desk", "246810");

		assertThat(codes.transactionOpenDuringChecks()).containsExactly(false, false);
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
		assertThat(events).contains(ApprovalExpired.class).matchingValue(ApprovalExpired::requestId, early);
	}

	@Test
	void remindDueRemindsEachPendingRequestOnce(AssertablePublishedEvents events) {
		policies.set(3, new ApprovalPolicy(new Count(2), Duration.ofMinutes(30), false, true));
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);
		approvals.approve(id, approvers.get(0));

		clock.advance(Duration.ofMinutes(15).minusSeconds(1));
		// Requests left over from other tests may be reminded too, so only this one is checked
		assertThat(approvals.remindDue()).doesNotContain(id);

		clock.advance(Duration.ofSeconds(1)); // half of its 30 minutes
		assertThat(approvals.remindDue()).contains(id);
		assertThat(approvals.remindDue()).doesNotContain(id);

		clock.advance(Duration.ofMinutes(12)); // 27 minutes, 90%
		assertThat(approvals.remindDue()).contains(id);
		assertThat(approvals.remindDue()).doesNotContain(id);

		clock.advance(Duration.ofMinutes(2));
		assertThat(approvals.remindDue()).doesNotContain(id);

		List<ApprovalReminderDue> reminders = new ArrayList<>();
		events.ofType(ApprovalReminderDue.class).matching(reminder -> reminder.requestId().equals(id))
			.forEach(reminders::add);
		assertThat(reminders).extracting(ApprovalReminderDue::reminder).containsExactly(Reminder.FIRST, Reminder.SECOND);
		assertThat(reminders).allSatisfy(reminder -> {
			assertThat(reminder.awaiting()).containsExactlyInAnyOrderElementsOf(approvers.subList(1, 4));
			assertThat(reminder.smsEnabled()).isTrue();
			assertThat(reminder.deadline()).isEqualTo(Instant.parse("2026-01-01T10:30:00Z"));
		});
	}

	@Test
	void remindDueNamesOnlyTheRequestsThatPublishedAReminder(AssertablePublishedEvents events) {
		RequestId settled = approvals.submit(ORDER, 3, requester, TITLE);
		approvals.cancel(settled, requester);
		directory.set(3, Set.of());
		RequestId nobody = approvals.submit(SubjectRef.of("trade-order", "44"), 3, requester, TITLE);

		clock.advance(Duration.ofMinutes(15)); // half of their 30 minutes

		assertThat(approvals.remindDue()).doesNotContain(settled, nobody);
		assertThat(events.ofType(ApprovalReminderDue.class)
			.matching(reminder -> reminder.requestId().equals(settled) || reminder.requestId().equals(nobody))).isEmpty();
	}

	@Test
	void remindDueReadsOnlyRequestsWithAReminderDue() {
		RequestId due = approvals.submit(ORDER, 3, requester, TITLE);
		RequestId settled = approvals.submit(SubjectRef.of("trade-order", "43"), 3, requester, TITLE);
		approvals.cancel(settled, requester);
		clock.advance(Duration.ofSeconds(1));
		RequestId notYet = approvals.submit(SubjectRef.of("trade-order", "44"), 3, requester, TITLE);

		clock.advance(Duration.ofMinutes(15).minusSeconds(1)); // half of the first one's 30 minutes, not yet the last's

		// Requests left over from other tests may be due too, so only these three are checked
		assertThat(dueNow()).contains(due.value()).doesNotContain(settled.value(), notYet.value());
	}

	@Test
	void remindDueReadsTheSecondReminderAt90PercentAndNoneFromTheDeadline() {
		RequestId early = approvals.submit(ORDER, 3, requester, TITLE);
		clock.advance(Duration.ofMinutes(15)); // half of its 30 minutes
		assertThat(approvals.remindDue()).contains(early);
		RequestId late = approvals.submit(SubjectRef.of("trade-order", "43"), 3, requester, TITLE);

		clock.advance(Duration.ofSeconds(1));
		assertThat(dueNow()).doesNotContain(early.value(), late.value());

		clock.advance(Duration.ofMinutes(12).minusSeconds(1)); // 27 minutes, 90% of the early one's time
		assertThat(dueNow()).contains(early.value()).doesNotContain(late.value());
		assertThat(approvals.remindDue()).contains(early);
		assertThat(dueNow()).doesNotContain(early.value());

		// the late one is first looked at after 90% of its time: its second reminder is due, its first never made
		clock.advance(Duration.ofMinutes(15)); // 27 minutes after it was submitted
		assertThat(dueNow()).contains(late.value());
		clock.advance(Duration.ofMinutes(3)); // its deadline
		assertThat(dueNow()).doesNotContain(late.value());
	}

	@Test
	void withStatusAnswersTheNewest200() {
		// a year after every other test's, so that these are the newest approved requests
		clock.set(Instant.parse("2090-01-01T10:00:00Z"));
		policies.set(0, new ApprovalPolicy(new QuorumRule.Auto(), Duration.ZERO, false, false));
		List<UUID> approved = new ArrayList<>();
		for (int i = 0; i < 201; i++) {
			clock.advance(Duration.ofSeconds(1));
			approved.add(approvals.submit(SubjectRef.of("trade-order", "a" + i), 0, requester, TITLE).value());
		}

		assertThat(approvals.withStatus(ApprovalStatus.APPROVED)).extracting(ApprovalView::id)
			.containsExactlyElementsOf(approved.reversed().subList(0, 200));
	}

	/**
	 * Of 201 pending requests, the one with the latest deadline is left out, and the others are listed the closest
	 * deadline first: neither by when they were submitted nor the newest 200.
	 */
	@Test
	void withStatusAnswersThe200MostUrgentPendingRequests() {
		// after the deadlines that ExpiryJobTests' job expires, and before every other test's, so that these are the
		// most urgent pending requests while the test runs; they are cancelled at its end, so that they take no other
		// test's places in the list
		clock.set(Instant.parse("1965-01-01T10:00:00Z"));
		policies.set(1, new ApprovalPolicy(new Count(1), Duration.ofHours(1), false, false));
		policies.set(2, new ApprovalPolicy(new Count(1), Duration.ofMinutes(10), false, false));
		List<RequestId> pending = new ArrayList<>();
		try {
			for (int i = 0; i < 201; i++) {
				clock.advance(Duration.ofSeconds(1));
				// each times out in 30 minutes, but the one in the middle in an hour and the last one in 10 minutes
				int level = i == 100 ? 1 : i == 200 ? 2 : 3;
				pending.add(approvals.submit(SubjectRef.of("trade-order", "p" + i), level, requester, TITLE));
			}

			List<UUID> expected = new ArrayList<>(List.of(pending.get(200).value()));
			for (int i = 0; i < 200; i++) {
				if (i != 100) {
					expected.add(pending.get(i).value());
				}
			}
			assertThat(approvals.withStatus(ApprovalStatus.PENDING_APPROVAL)).extracting(ApprovalView::id)
				.containsExactlyElementsOf(expected);
		}
		finally {
			pending.forEach(id -> approvals.cancel(id, requester));
		}
	}

	@Test
	void aListReadsTheCollectionsOfItsRequestsInBatches() {
		// not the shared field: the requests of the other tests would be listed too
		UserId owner = UserId.random();
		for (int i = 0; i < 30; i++) {
			approvals.submit(SubjectRef.of("trade-order", "7" + i), 3, owner, TITLE);
		}
		Statements statements = new Statements();

		List<ApprovalView> listed = tx.execute(status -> {
			entityManager.unwrap(Session.class).addEventListeners(statements);
			return approvals.requestedBy(owner, 10);
		});

		assertThat(listed).hasSize(30);
		// the pending requests, the settled ones, and each of the three collections of all 30 at once: not one query
		// for every collection of every request
		assertThat(statements.executed()).isEqualTo(2 + 3);
	}

	@Test
	void aReminderSavedMeanwhileDoesNotFailTheDecision() {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);
		clock.advance(Duration.ofMinutes(15)); // half of its 30 minutes: the first reminder is due

		decideWhileReminded(id, approvers.get(0));

		ApprovalView view = approvals.view(id);
		assertThat(view.approvals()).isOne();
		assertThat(view.status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
	}

	@Test
	void aDecisionKeepsTheReminderMark(AssertablePublishedEvents events) {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);
		clock.advance(Duration.ofMinutes(15)); // half of its 30 minutes: the first reminder is due

		decideWhileReminded(id, approvers.get(0));

		// the decision did not write over the mark: the reminder is not made again
		assertThat(approvals.remindDue()).doesNotContain(id);
		assertThat(events.ofType(ApprovalReminderDue.class).matching(reminder -> reminder.requestId().equals(id)))
			.singleElement()
			.satisfies(reminder -> assertThat(reminder.reminder()).isEqualTo(Reminder.FIRST));
	}

	/**
	 * Two runs read a request whose reminder is due, as on two instances at once: the one that comes to mark it second
	 * finds it marked, and so publishes nothing.
	 */
	@Test
	void aReminderIsMarkedOnceByRunsThatReadTheRequestAtOnce() {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);
		clock.advance(Duration.ofMinutes(15)); // half of its 30 minutes: the first reminder is due
		ApprovalRequest late = tx.execute(status -> repository.findById(id.value()).orElseThrow());

		assertThat(approvals.remindDue()).contains(id);

		assertThat(late.remindIfDue(clock.instant())).isTrue();
		boolean markedAgain = tx.execute(status -> repository.markReminder(late));
		assertThat(markedAgain).isFalse();
	}

	/**
	 * A reminder run reads a request that a decision is settling, and comes to mark it while the decision holds it: the
	 * request is settled by the time the mark is written, so nothing is marked or published, then or later.
	 */
	@Test
	void aReminderReadBeforeADecisionThatSettlesTheRequestPublishesNothing(AssertablePublishedEvents events)
			throws Exception {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);
		clock.advance(Duration.ofMinutes(15)); // half of its 30 minutes: the first reminder is due

		List<RequestId> reminded = remindWhileDeciding(id,
				request -> request.rejectAsAdmin(UserId.random(), "No longer needed", clock.instant()));

		assertThat(reminded).doesNotContain(id);
		assertThat(approvals.remindDue()).doesNotContain(id);
		assertThat(events.ofType(ApprovalReminderDue.class).matching(reminder -> reminder.requestId().equals(id)))
			.isEmpty();
	}

	/**
	 * A reminder run reads a request before an approver decides on it, and comes to mark it while the decision holds
	 * it: the request changed since it was read, so the run marks and publishes nothing, rather than a reminder that
	 * names the approver who decided. The next run reminds the approvers who are left.
	 */
	@Test
	void aReminderReadBeforeADecisionIsLeftToTheNextRun(AssertablePublishedEvents events) throws Exception {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);
		clock.advance(Duration.ofMinutes(15)); // half of its 30 minutes: the first reminder is due

		List<RequestId> reminded = remindWhileDeciding(id,
				request -> request.approve(approvers.get(0), clock.instant()));

		assertThat(reminded).doesNotContain(id);
		assertThat(approvals.remindDue()).contains(id);
		assertThat(events.ofType(ApprovalReminderDue.class).matching(reminder -> reminder.requestId().equals(id)))
			.singleElement()
			.satisfies(reminder -> {
				assertThat(reminder.reminder()).isEqualTo(Reminder.FIRST);
				assertThat(reminder.awaiting()).containsExactlyInAnyOrderElementsOf(approvers.subList(1, 4));
			});
	}

	@Test
	void aReminderIsMarkedOnlyInATransactionOfTheCaller() {
		RequestId id = approvals.submit(ORDER, 3, requester, TITLE);
		clock.advance(Duration.ofMinutes(15)); // half of its 30 minutes: the first reminder is due
		ApprovalRequest request = tx.execute(status -> repository.findById(id.value()).orElseThrow());
		assertThat(request.remindIfDue(clock.instant())).isTrue();

		assertThatThrownBy(() -> repository.markReminder(request)).isInstanceOf(IllegalTransactionStateException.class);
		// nothing was marked: the run makes the reminder
		assertThat(approvals.remindDue()).contains(id);
	}

	/**
	 * Another instance expires one of two due requests while this one is expiring it: this one's expiry of that request
	 * fails on its version, and the other request expires all the same.
	 */
	@Test
	void oneConflictDoesNotUndoTheOtherExpiries(AssertablePublishedEvents events) {
		RequestId contested = approvals.submit(ORDER, 3, requester, TITLE);
		RequestId other = approvals.submit(SubjectRef.of("trade-order", "43"), 3, requester, TITLE);
		clock.advance(Duration.ofMinutes(30)); // their deadline
		whileExpiring.then(contested, () -> separately().executeWithoutResult(status -> {
			ApprovalRequest elsewhere = repository.findById(contested.value()).orElseThrow();
			elsewhere.expireIfDue(clock.instant());
			repository.save(elsewhere);
		}));

		// Requests left over from other tests may expire too, so only these two are checked
		assertThat(approvals.expireDue()).contains(other).doesNotContain(contested);

		assertThat(approvals.statusOf(other)).isEqualTo(ApprovalStatus.EXPIRED);
		assertThat(events).contains(ApprovalExpired.class).matchingValue(ApprovalExpired::requestId, other);
		// expired once, by the other instance
		assertThat(approvals.statusOf(contested)).isEqualTo(ApprovalStatus.EXPIRED);
	}

	/**
	 * Decides as a decision does, in one transaction that loads the request and commits the decision, while the first
	 * reminder is marked and published in between, from a transaction of its own.
	 */
	private void decideWhileReminded(RequestId id, UserId approver) {
		tx.executeWithoutResult(decision -> {
			ApprovalRequest request = repository.findById(id.value()).orElseThrow();
			List<RequestId> reminded = separately().execute(reminder -> approvals.remindDue());
			assertThat(reminded).contains(id);
			request.approve(approver, clock.instant());
			repository.save(request);
		});
	}

	/**
	 * Runs remindDue() while a decision on the request is under way on a thread of its own, as another person's
	 * decision comes: the decision holds the request, the run reads the request as it was and comes to mark it, and the
	 * decision commits only once the mark waits behind it, so that the two overlap every time. Returns what the run
	 * returned.
	 */
	private List<RequestId> remindWhileDeciding(RequestId id, Consumer<ApprovalRequest> decision) throws Exception {
		CountDownLatch held = new CountDownLatch(1);
		try (ExecutorService decider = Executors.newSingleThreadExecutor()) {
			Future<?> decided = decider.submit(() -> tx.executeWithoutResult(status -> {
				ApprovalRequest request = repository.findById(id.value()).orElseThrow();
				decision.accept(request);
				repository.saveAndFlush(request);
				held.countDown();
				awaitAWaiterBehindThisTransaction(jdbc);
			}));
			assertThat(held.await(30, TimeUnit.SECONDS)).as("the decision holds the request").isTrue();
			List<RequestId> reminded = approvals.remindDue();
			decided.get(30, TimeUnit.SECONDS);
			return reminded;
		}
	}

	/** The requests whose reminder the reminder job finds due now. */
	private List<UUID> dueNow() {
		return repository.findIdsWithAReminderDue(clock.instant());
	}

	/** Transactions apart from any that the test has open, as another thread or another instance has them. */
	private TransactionTemplate separately() {
		TransactionTemplate separate = new TransactionTemplate(tx.getTransactionManager());
		separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		return separate;
	}

	/**
	 * Opens a request at a level that asks for a code and for {@code approvalsNeeded} approvals. {@code approver}
	 * reads {@code code} from their phone.
	 */
	private RequestId atACodeLevel(int approvalsNeeded, UserId approver, String code) {
		policies.set(3, new ApprovalPolicy(new Count(approvalsNeeded), Duration.ofMinutes(30), true, false));
		codes.give(approver, code);
		return approvals.submit(ORDER, 3, requester, TITLE);
	}

	private static void assertViolation(ThrowingCallable action, Violation expected) {
		assertThatThrownBy(action).isInstanceOfSatisfying(ApprovalRuleViolation.class,
				e -> assertThat(e.violation()).isEqualTo(expected));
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

		@Bean
		StubCodes stubCodes() {
			return new StubCodes();
		}

		@Bean
		WhileExpiring whileExpiring() {
			return new WhileExpiring();
		}
	}

	/** Counts the statements that a session runs once it is added to it. */
	static class Statements implements SessionEventListener {

		private int executed;

		@Override
		public void jdbcExecuteStatementStart() {
			executed++;
		}

		int executed() {
			return executed;
		}
	}

	/** Runs an action when a request expires, before its expiry commits: what another instance may do meanwhile. */
	static class WhileExpiring {

		private final Map<RequestId, Runnable> actions = new ConcurrentHashMap<>();

		/** {@code action} runs once, when {@code id} is next expired. */
		void then(RequestId id, Runnable action) {
			actions.put(id, action);
		}

		@EventListener
		void on(ApprovalExpired event) {
			Runnable action = actions.remove(event.requestId());
			if (action != null) {
				action.run();
			}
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

	/**
	 * Accepts the one code each person was given, tells the one they used as used, and notes who was asked and whether a
	 * transaction was open.
	 */
	static class StubCodes implements CodeVerifier {

		private final Map<UserId, String> known = new HashMap<>();
		private final Map<UserId, String> spent = new HashMap<>();
		private final Set<UserId> closed = new HashSet<>();
		private final List<UserId> asked = new ArrayList<>();
		private final List<Boolean> transactionOpen = new ArrayList<>();
		private Runnable meanwhile;

		void reset() {
			known.clear();
			spent.clear();
			closed.clear();
			asked.clear();
			transactionOpen.clear();
			meanwhile = null;
		}

		/** {@code user} reads {@code code} from their phone. */
		void give(UserId user, String code) {
			known.put(user, code);
		}

		/** {@code user} used {@code code} already. */
		void used(UserId user, String code) {
			spent.put(user, code);
		}

		/** {@code action} happens while the next code is checked, as someone else's decision may. */
		void whileChecking(Runnable action) {
			meanwhile = action;
		}

		/** Code entry is closed for {@code user}. */
		void lock(UserId user) {
			closed.add(user);
		}

		/** Whom the engine asked about a code, in order. */
		List<UserId> asked() {
			return asked;
		}

		/** For each check, whether the caller had a transaction open. */
		List<Boolean> transactionOpenDuringChecks() {
			return transactionOpen;
		}

		@Override
		public CodeVerdict verify(UserId user, String code) {
			asked.add(user);
			transactionOpen.add(TransactionSynchronizationManager.isActualTransactionActive());
			if (meanwhile != null) {
				Runnable action = meanwhile;
				meanwhile = null;
				action.run();
			}
			if (closed.contains(user)) {
				return CodeVerdict.LOCKED;
			}
			if (code.equals(spent.get(user))) {
				return CodeVerdict.USED;
			}
			return code.equals(known.get(user)) ? CodeVerdict.ACCEPTED : CodeVerdict.REFUSED;
		}
	}
}

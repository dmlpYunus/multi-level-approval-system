package io.github.dmlpyunus.approvalsystem.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalCancelled;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalExpired;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalGranted;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRejected;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalReminderDue;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalReminderDue.Reminder;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRequested;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.DecisionRecorded;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalRuleViolation.Violation;
import io.github.dmlpyunus.approvalsystem.approval.Decision.Verdict;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule.All;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule.Auto;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule.Count;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule.Majority;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/** The rules of docs/business-rules.md, sections 2 to 6, including the worked examples of section 9. */
class ApprovalRequestTest {

	static final Instant NOW = Instant.parse("2026-01-01T10:00:00Z");
	static final Duration ONE_HOUR = Duration.ofMinutes(60);
	static final SubjectRef ORDER = SubjectRef.of("trade-order", "42");
	static final String TITLE = "Test request";

	final UserId requester = UserId.random();
	final UserId admin = UserId.random();

	static List<UserId> approvers(int count) {
		return IntStream.range(0, count).mapToObj(i -> UserId.random()).toList();
	}

	static ApprovalPolicy policy(QuorumRule rule) {
		return new ApprovalPolicy(rule, ONE_HOUR, false, false);
	}

	ApprovalRequest submit(QuorumRule rule, List<UserId> candidates) {
		ApprovalRequest request = ApprovalRequest.submit(ORDER, 3, requester, TITLE, List.of(), policy(rule),
				candidates, NOW);
		request.pullEvents();
		return request;
	}

	ApprovalRequest submitWith(String title, List<Detail> details) {
		return ApprovalRequest.submit(ORDER, 3, requester, title, details, policy(new Count(2)), approvers(3), NOW);
	}

	static List<Detail> detailsNumbered(int count) {
		return IntStream.rangeClosed(1, count).mapToObj(i -> new Detail("Label " + i, "Value " + i)).toList();
	}

	static void assertViolation(ThrowingCallable action, Violation violation) {
		assertThatThrownBy(action).isInstanceOfSatisfying(ApprovalRuleViolation.class,
				e -> assertThat(e.violation()).isEqualTo(violation));
	}

	@Nested
	class Reasons {

		@Test
		void aDecisionKeepsItsReason() {
			List<UserId> approvers = approvers(3);
			ApprovalRequest request = submit(new Count(2), approvers);

			request.reject(approvers.get(0), "Amount far above the usual volume.", NOW);

			assertThat(request.votes()).singleElement().satisfies(vote -> {
				assertThat(vote.approverId()).isEqualTo(approvers.get(0).value());
				assertThat(vote.verdict()).isEqualTo(Verdict.REJECT);
				assertThat(vote.decidedAt()).isEqualTo(NOW);
				assertThat(vote.reason()).isEqualTo("Amount far above the usual volume.");
			});
			assertThat(request.pullEvents()).singleElement().isInstanceOfSatisfying(DecisionRecorded.class, e -> {
				assertThat(e.reason()).isEqualTo("Amount far above the usual volume.");
				assertThat(e.occurredAt()).isEqualTo(NOW);
			});
		}

		@Test
		void aReasonIsOptional() {
			List<UserId> approvers = approvers(3);
			ApprovalRequest request = submit(new Count(2), approvers);

			request.approve(approvers.get(0), NOW);
			request.approve(approvers.get(1), "   ", NOW);

			assertThat(request.votes()).extracting(VoteView::reason).containsOnlyNulls();
		}

		@Test
		void aReasonHasAtMost500Characters() {
			List<UserId> approvers = approvers(3);
			ApprovalRequest request = submit(new Count(2), approvers);

			assertThatThrownBy(() -> request.approve(approvers.get(0), "x".repeat(501), NOW))
				.isInstanceOf(IllegalArgumentException.class);
			request.approve(approvers.get(0), "x".repeat(500), NOW);
			assertThat(request.votes()).hasSize(1);
		}
	}

	@Nested
	class Submission {

		@Test
		void automaticPolicyApprovesImmediately() {
			ApprovalRequest request = ApprovalRequest.submit(ORDER, 0, requester, TITLE, List.of(),
					new ApprovalPolicy(new Auto(), Duration.ZERO, false, false), approvers(3), NOW);

			assertThat(request.status()).isEqualTo(ApprovalStatus.APPROVED);
			// every request is announced, so the audit trail shows who asked for an automatic approval too
			List<Object> events = request.pullEvents();
			assertThat(events).hasSize(2);
			assertThat(events.getFirst()).isInstanceOfSatisfying(ApprovalRequested.class, e -> {
				assertThat(e.requester()).isEqualTo(requester);
				assertThat(e.quorum().automatic()).isTrue();
			});
			assertThat(events.getLast()).isInstanceOfSatisfying(ApprovalGranted.class, e -> {
				assertThat(e.subject()).isEqualTo(ORDER);
				assertThat(e.bypassedBy()).isNull();
				assertThat(e.occurredAt()).isEqualTo(NOW);
			});
		}

		@Test
		void otherPoliciesWaitForApprovalUntilTheDeadline() {
			List<UserId> candidates = approvers(5);
			ApprovalRequest request = ApprovalRequest.submit(ORDER, 3, requester, TITLE, List.of(),
					new ApprovalPolicy(new Count(2), ONE_HOUR, false, false), candidates, NOW);

			assertThat(request.status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
			assertThat(request.deadline()).isEqualTo(Instant.parse("2026-01-01T11:00:00Z"));
			assertThat(request.pullEvents()).singleElement().isInstanceOfSatisfying(ApprovalRequested.class, e -> {
				assertThat(e.level()).isEqualTo(3);
				assertThat(e.requester()).isEqualTo(requester);
				assertThat(e.eligibleApprovers()).containsExactlyInAnyOrderElementsOf(candidates);
				assertThat(e.quorum().required()).isEqualTo(2);
				assertThat(e.deadline()).isEqualTo(Instant.parse("2026-01-01T11:00:00Z"));
				assertThat(e.occurredAt()).isEqualTo(NOW);
			});
		}

		@Test
		void requesterIsNeverAnEligibleApprover() {
			List<UserId> candidates = new ArrayList<>(approvers(2));
			candidates.add(requester);

			ApprovalRequest request = submit(new All(), candidates);

			assertThat(request.quorum().eligible()).isEqualTo(2);
			assertViolation(() -> request.approve(requester, NOW), Violation.OWN_REQUEST);
		}

		@Test
		void duplicateCandidatesAreCountedOnce() {
			UserId approver = UserId.random();

			ApprovalRequest request = submit(new All(), List.of(approver, approver));

			assertThat(request.quorum().eligible()).isEqualTo(1);
		}

		@Test
		void aRequestKeepsItsTitleAndDetailsInOrder() {
			List<Detail> details = List.of(new Detail("Alıcı", "1.200.000"), new Detail("Kanal", "SMS ve e-posta"));
			ApprovalRequest request = ApprovalRequest.submit(ORDER, 3, requester,
					"  Bakım duyurusu, tüm kullanıcılar ", details, policy(new Count(2)), approvers(3), NOW);

			assertThat(request.title()).isEqualTo("Bakım duyurusu, tüm kullanıcılar");
			assertThat(request.details()).containsExactlyElementsOf(details);
			assertThat(request.pullEvents().getFirst()).isInstanceOfSatisfying(ApprovalRequested.class, event -> {
				assertThat(event.title()).isEqualTo("Bakım duyurusu, tüm kullanıcılar");
				assertThat(event.details()).containsExactlyElementsOf(details);
			});
		}

		@Test
		void theDetailsAreACopyThatCannotBeChanged() {
			List<Detail> given = new ArrayList<>(List.of(new Detail("Kanal", "SMS")));
			ApprovalRequest request = submitWith(TITLE, given);

			given.add(new Detail("Alıcı", "1.200.000"));

			assertThat(request.details()).containsExactly(new Detail("Kanal", "SMS"));
			assertThatThrownBy(() -> request.details().add(new Detail("Alıcı", "1.200.000")))
				.isInstanceOf(UnsupportedOperationException.class);
		}

		@Test
		void theTitleIsRequiredAndAtMost120Characters() {
			assertThatIllegalArgumentException().isThrownBy(() -> submitWith(null, List.of()));
			assertThatIllegalArgumentException().isThrownBy(() -> submitWith("", List.of()));
			assertThatIllegalArgumentException().isThrownBy(() -> submitWith("   ", List.of()));
			assertThatIllegalArgumentException().isThrownBy(() -> submitWith("x".repeat(121), List.of()));

			assertThat(submitWith("x".repeat(120), List.of()).title()).isEqualTo("x".repeat(120));
			// the length is that of the title without the spaces around it
			assertThat(submitWith("  " + "x".repeat(120) + " ", List.of()).title()).isEqualTo("x".repeat(120));
		}

		@Test
		void detailsAreLimited() {
			assertThatIllegalArgumentException().isThrownBy(() -> submitWith(TITLE, detailsNumbered(13)));
			assertThatIllegalArgumentException().isThrownBy(() -> new Detail("x".repeat(41), "value"));
			assertThatIllegalArgumentException().isThrownBy(() -> new Detail("label", "x".repeat(201)));
			assertThatIllegalArgumentException().isThrownBy(() -> new Detail(" ", "value"));
			assertThatIllegalArgumentException().isThrownBy(() -> new Detail("label", " "));
			assertThatIllegalArgumentException().isThrownBy(() -> new Detail(null, "value"));
			assertThatIllegalArgumentException().isThrownBy(() -> new Detail("label", null));
			assertThatIllegalArgumentException().isThrownBy(
					() -> submitWith(TITLE, List.of(new Detail("Kanal", "SMS"), new Detail("Kanal", "E-posta"))));

			// the limits themselves are allowed, and so is a request without details
			List<Detail> longest = List.of(new Detail("x".repeat(40), "y".repeat(200)));
			assertThat(submitWith(TITLE, longest).details()).containsExactlyElementsOf(longest);
			List<Detail> twelve = detailsNumbered(12);
			assertThat(submitWith(TITLE, twelve).details()).containsExactlyElementsOf(twelve);
			assertThat(submitWith(TITLE, List.of()).details()).isEmpty();
		}
	}

	@Nested
	class Decisions {

		@Test
		void staysPendingUntilEnoughApprovals() {
			List<UserId> a = approvers(5);
			ApprovalRequest request = submit(new Count(2), a);

			request.approve(a.get(0), NOW);

			assertThat(request.status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
			assertThat(request.pullEvents()).singleElement().isInstanceOfSatisfying(DecisionRecorded.class, e -> {
				assertThat(e.approver()).isEqualTo(a.get(0));
				assertThat(e.verdict()).isEqualTo(Verdict.APPROVE);
				assertThat(e.subject()).isEqualTo(ORDER);
			});
		}

		@Test
		void isApprovedTheMomentTheQuorumIsReached() {
			List<UserId> a = approvers(5);
			ApprovalRequest request = submit(new Count(2), a);

			request.approve(a.get(0), NOW);
			request.approve(a.get(1), NOW);

			assertThat(request.status()).isEqualTo(ApprovalStatus.APPROVED);
			// every decision is announced, and the outcome comes after the decision that caused it
			assertThat(request.pullEvents()).hasSize(3).last().isInstanceOfSatisfying(ApprovalGranted.class,
					e -> assertThat(e.bypassedBy()).isNull());
		}

		@Test
		void rejectsOnlyWhenApprovalBecomesImpossible() {
			// E = 5, R = 2: rejected once rejections > E - R = 3
			List<UserId> a = approvers(5);
			ApprovalRequest request = submit(new Count(2), a);

			request.reject(a.get(0), NOW);
			request.reject(a.get(1), NOW);
			request.reject(a.get(2), NOW);
			assertThat(request.status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);

			request.reject(a.get(3), NOW);
			assertThat(request.status()).isEqualTo(ApprovalStatus.REJECTED);
			assertThat(request.pullEvents()).hasSize(5).last().isInstanceOfSatisfying(ApprovalRejected.class,
					e -> assertThat(e.rejectedByAdmin()).isNull());
		}

		@Test
		void majorityOfFourIsRejectedBySecondRejection() {
			// E = 4, R = 3: rejected once rejections > 1
			List<UserId> a = approvers(4);
			ApprovalRequest request = submit(new Majority(), a);

			request.reject(a.get(0), NOW);
			assertThat(request.status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);

			request.reject(a.get(1), NOW);
			assertThat(request.status()).isEqualTo(ApprovalStatus.REJECTED);
		}

		@Test
		void allMeansASingleRejectionRejects() {
			List<UserId> a = approvers(3);
			ApprovalRequest request = submit(new All(), a);

			request.approve(a.get(0), NOW);
			request.reject(a.get(1), NOW);

			assertThat(request.status()).isEqualTo(ApprovalStatus.REJECTED);
		}

		@Test
		void reducedQuorumIsReachedWithTheAvailableApprovers() {
			// Policy asks for 3, only 2 eligible: R falls back to 2
			List<UserId> a = approvers(2);
			ApprovalRequest request = ApprovalRequest.submit(ORDER, 4, requester, TITLE, List.of(),
					new ApprovalPolicy(new Count(3), ONE_HOUR, false, false), a, NOW);

			assertThat(request.pullEvents()).singleElement().isInstanceOfSatisfying(ApprovalRequested.class,
					e -> assertThat(e.quorum().reduced()).isTrue());

			request.approve(a.get(0), NOW);
			assertThat(request.status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
			request.approve(a.get(1), NOW);
			assertThat(request.status()).isEqualTo(ApprovalStatus.APPROVED);
		}

		@Test
		void onlyEligibleApproversMayDecide() {
			ApprovalRequest request = submit(new Count(1), approvers(3));

			assertViolation(() -> request.approve(UserId.random(), NOW), Violation.NOT_ELIGIBLE);
			assertViolation(() -> request.reject(UserId.random(), NOW), Violation.NOT_ELIGIBLE);
		}

		@Test
		void eachApproverDecidesOnce() {
			List<UserId> a = approvers(3);
			ApprovalRequest request = submit(new Count(2), a);

			request.approve(a.get(0), NOW);

			assertViolation(() -> request.approve(a.get(0), NOW), Violation.ALREADY_DECIDED);
			assertViolation(() -> request.reject(a.get(0), NOW), Violation.ALREADY_DECIDED);
		}

		@Test
		void decisionsAfterTheOutcomeAreRefused() {
			List<UserId> a = approvers(3);
			ApprovalRequest request = submit(new Count(1), a);
			request.approve(a.get(0), NOW);

			assertViolation(() -> request.approve(a.get(1), NOW), Violation.NOT_PENDING);
			assertViolation(() -> request.reject(a.get(2), NOW), Violation.NOT_PENDING);
		}

		@Test
		void decisionsAtOrAfterTheDeadlineAreRefused() {
			List<UserId> a = approvers(3);
			ApprovalRequest request = submit(new Count(1), a);

			assertViolation(() -> request.approve(a.get(0), NOW.plus(ONE_HOUR)), Violation.DEADLINE_PASSED);
			assertViolation(() -> request.reject(a.get(0), NOW.plus(ONE_HOUR)), Violation.DEADLINE_PASSED);
			assertThat(request.status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
		}

		@Test
		void aDecisionJustBeforeTheDeadlineCounts() {
			List<UserId> a = approvers(3);
			ApprovalRequest request = submit(new Count(1), a);

			request.approve(a.get(0), NOW.plus(ONE_HOUR).minusMillis(1));

			assertThat(request.status()).isEqualTo(ApprovalStatus.APPROVED);
		}
	}

	@Nested
	class NoEligibleApprovers {

		@Test
		void onlyAnAdminCanDecide() {
			ApprovalRequest request = submit(new Count(2), List.of());

			assertThat(request.quorum().adminOnly()).isTrue();
			assertThat(request.status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
			assertViolation(() -> request.approve(UserId.random(), NOW), Violation.NOT_ELIGIBLE);

			request.bypass(admin, "No approver at level 5 this week", NOW);
			assertThat(request.status()).isEqualTo(ApprovalStatus.APPROVED);
		}
	}

	@Nested
	class Expiry {

		@Test
		void staysPendingBeforeTheDeadline() {
			ApprovalRequest request = submit(new Count(1), approvers(2));

			assertThat(request.expireIfDue(NOW.plus(ONE_HOUR).minusMillis(1))).isFalse();
			assertThat(request.status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
			assertThat(request.pullEvents()).isEmpty();
		}

		@Test
		void expiresAtTheDeadline() {
			ApprovalRequest request = submit(new Count(1), approvers(2));

			assertThat(request.expireIfDue(NOW.plus(ONE_HOUR))).isTrue();
			assertThat(request.status()).isEqualTo(ApprovalStatus.EXPIRED);
			assertThat(request.pullEvents()).singleElement().isInstanceOf(ApprovalExpired.class);
		}

		@Test
		void aDecidedRequestDoesNotExpire() {
			List<UserId> a = approvers(2);
			ApprovalRequest request = submit(new Count(1), a);
			request.approve(a.get(0), NOW);
			request.pullEvents();

			assertThat(request.expireIfDue(NOW.plus(ONE_HOUR))).isFalse();
			assertThat(request.status()).isEqualTo(ApprovalStatus.APPROVED);
		}

		@Test
		void anExpiredRequestCannotBeApprovedByAnyone() {
			List<UserId> a = approvers(2);
			ApprovalRequest request = submit(new Count(1), a);
			request.expireIfDue(NOW.plus(ONE_HOUR));

			assertViolation(() -> request.approve(a.get(0), NOW.plus(ONE_HOUR)), Violation.NOT_PENDING);
			assertViolation(() -> request.bypass(admin, "Too late", NOW.plus(ONE_HOUR)), Violation.NOT_PENDING);
		}
	}

	@Nested
	class Reminders {

		@Test
		void remindAtHalfAndNinetyPercentOfTheTimeout() {
			ApprovalRequest request = submit(new Count(1), approvers(2));

			assertThat(request.firstReminderAt()).isEqualTo(Instant.parse("2026-01-01T10:30:00Z"));
			assertThat(request.secondReminderAt()).isEqualTo(Instant.parse("2026-01-01T10:54:00Z"));
		}
	}

	/**
	 * A level-1 request that needs two approvals of three eligible approvers, with ten minutes and SMS: one of the
	 * three approved, so two are awaited. Its reminders are due at 5:00 and 9:00.
	 */
	@Nested
	class RemindersDue {

		static final Instant HALF = NOW.plus(Duration.ofMinutes(5));
		static final Instant NINETY_PERCENT = NOW.plus(Duration.ofMinutes(9));

		final List<UserId> approvers = approvers(3);
		ApprovalRequest request;

		@BeforeEach
		void open() {
			request = openWith(true, approvers);
			request.approve(approvers.get(0), NOW);
			request.pullEvents();
		}

		ApprovalRequest openWith(boolean smsEnabled, List<UserId> candidates) {
			ApprovalRequest opened = ApprovalRequest.submit(ORDER, 1, requester, TITLE, List.of(),
					new ApprovalPolicy(new Count(2), Duration.ofMinutes(10), false, smsEnabled), candidates, NOW);
			opened.pullEvents();
			return opened;
		}

		@Test
		void theFirstReminderIsDueAtHalfTime() {
			assertThat(request.remindIfDue(HALF.minusSeconds(1))).isFalse();
			assertThat(request.pullEvents()).isEmpty();

			assertThat(request.remindIfDue(HALF)).isTrue();

			assertThat(request.pullEvents()).singleElement().isInstanceOfSatisfying(ApprovalReminderDue.class, e -> {
				assertThat(e.requestId()).isEqualTo(request.id());
				assertThat(e.subject()).isEqualTo(ORDER);
				assertThat(e.reminder()).isEqualTo(Reminder.FIRST);
				assertThat(e.awaiting()).containsExactlyInAnyOrder(approvers.get(1), approvers.get(2));
				assertThat(e.smsEnabled()).isTrue();
				assertThat(e.deadline()).isEqualTo(NOW.plus(Duration.ofMinutes(10)));
				assertThat(e.occurredAt()).isEqualTo(HALF);
			});
		}

		@Test
		void theEventCarriesTheSmsSettingOfTheLevel() {
			ApprovalRequest withoutSms = openWith(false, approvers);

			withoutSms.remindIfDue(HALF);

			assertThat(withoutSms.pullEvents()).singleElement()
				.isInstanceOfSatisfying(ApprovalReminderDue.class, e -> assertThat(e.smsEnabled()).isFalse());
		}

		@Test
		void anApproverWhoRejectedIsNotAwaitedEither() {
			ApprovalRequest oneRejection = openWith(true, approvers);
			oneRejection.reject(approvers.get(2), NOW);
			oneRejection.pullEvents();

			oneRejection.remindIfDue(HALF);

			assertThat(oneRejection.pullEvents()).singleElement()
				.isInstanceOfSatisfying(ApprovalReminderDue.class,
						e -> assertThat(e.awaiting()).containsExactlyInAnyOrder(approvers.get(0), approvers.get(1)));
		}

		@Test
		void theSecondReminderIsDueAtNinetyPercent() {
			request.remindIfDue(HALF);
			request.pullEvents();

			assertThat(request.remindIfDue(NINETY_PERCENT.minusSeconds(1))).isFalse();
			assertThat(request.pullEvents()).isEmpty();

			assertThat(request.remindIfDue(NINETY_PERCENT)).isTrue();

			assertThat(request.pullEvents()).singleElement().isInstanceOfSatisfying(ApprovalReminderDue.class, e -> {
				assertThat(e.reminder()).isEqualTo(Reminder.SECOND);
				assertThat(e.awaiting()).containsExactlyInAnyOrder(approvers.get(1), approvers.get(2));
				assertThat(e.smsEnabled()).isTrue();
				assertThat(e.occurredAt()).isEqualTo(NINETY_PERCENT);
			});
		}

		@Test
		void aLateCheckSendsOnlyTheSecondReminder() {
			assertThat(request.remindIfDue(NOW.plus(Duration.ofMinutes(9)).plusSeconds(30))).isTrue();

			assertThat(request.pullEvents()).singleElement()
				.isInstanceOfSatisfying(ApprovalReminderDue.class, e -> assertThat(e.reminder()).isEqualTo(Reminder.SECOND));

			// the first one is done with: it is not sent late, after the second
			assertThat(request.remindIfDue(NOW.plus(Duration.ofMinutes(9)).plusSeconds(45))).isFalse();
			assertThat(request.pullEvents()).isEmpty();
		}

		@Test
		void eachReminderIsDueOnce() {
			assertThat(request.remindIfDue(HALF)).isTrue();
			assertThat(request.remindIfDue(HALF)).isFalse();
			assertThat(request.remindIfDue(HALF.plusSeconds(60))).isFalse();
			assertThat(request.pullEvents()).extracting(e -> ((ApprovalReminderDue) e).reminder())
				.containsExactly(Reminder.FIRST);

			assertThat(request.remindIfDue(NINETY_PERCENT)).isTrue();
			assertThat(request.remindIfDue(NINETY_PERCENT)).isFalse();
			assertThat(request.remindIfDue(NINETY_PERCENT.plusSeconds(59))).isFalse();
			assertThat(request.pullEvents()).extracting(e -> ((ApprovalReminderDue) e).reminder())
				.containsExactly(Reminder.SECOND);
		}

		@Test
		void aSettledOrExpiredRequestIsNotReminded() {
			ApprovalRequest approved = openWith(true, approvers);
			approved.approve(approvers.get(0), NOW);
			approved.approve(approvers.get(1), NOW);
			ApprovalRequest rejected = openWith(true, approvers);
			rejected.rejectAsAdmin(admin, "Not today", NOW);
			ApprovalRequest cancelled = openWith(true, approvers);
			cancelled.cancel(requester, NOW);
			ApprovalRequest expired = openWith(true, approvers);
			expired.expireIfDue(NOW.plus(Duration.ofMinutes(10)));
			ApprovalRequest automatic = ApprovalRequest.submit(ORDER, 0, requester, TITLE, List.of(),
					new ApprovalPolicy(new Auto(), Duration.ZERO, false, true), approvers, NOW);

			for (ApprovalRequest settled : List.of(approved, rejected, cancelled, expired, automatic)) {
				settled.pullEvents();
				assertThat(settled.remindIfDue(HALF)).isFalse();
				assertThat(settled.remindIfDue(NINETY_PERCENT)).isFalse();
				assertThat(settled.pullEvents()).isEmpty();
			}
		}

		@Test
		void aRequestAtItsDeadlineIsNotReminded() {
			assertThat(request.remindIfDue(NOW.plus(Duration.ofMinutes(10)))).isFalse();
			assertThat(request.remindIfDue(NOW.plus(Duration.ofMinutes(11)))).isFalse();
			assertThat(request.pullEvents()).isEmpty();
		}

		@Test
		void aRequestWithNobodyAwaitingIsMarkedButNotReminded() {
			ApprovalRequest nobody = openWith(true, List.of());

			assertThat(nobody.remindIfDue(HALF)).isTrue();
			assertThat(nobody.pullEvents()).isEmpty();
			assertThat(nobody.remindIfDue(HALF)).isFalse();

			assertThat(nobody.remindIfDue(NINETY_PERCENT)).isTrue();
			assertThat(nobody.pullEvents()).isEmpty();
			assertThat(nobody.remindIfDue(NINETY_PERCENT)).isFalse();
		}
	}

	@Nested
	class AdminActions {

		@Test
		void bypassApprovesAloneAndRecordsWhoAndWhy() {
			ApprovalRequest request = submit(new All(), approvers(4));

			request.bypass(admin, "Market closes in 5 minutes", NOW);

			assertThat(request.status()).isEqualTo(ApprovalStatus.APPROVED);
			assertThat(request.pullEvents()).singleElement().isInstanceOfSatisfying(ApprovalGranted.class, e -> {
				assertThat(e.bypassedBy()).isEqualTo(admin);
				assertThat(e.reason()).isEqualTo("Market closes in 5 minutes");
			});
		}

		@Test
		void bypassNeedsAReason() {
			ApprovalRequest request = submit(new All(), approvers(2));

			assertViolation(() -> request.bypass(admin, " ", NOW), Violation.REASON_REQUIRED);
			assertViolation(() -> request.bypass(admin, null, NOW), Violation.REASON_REQUIRED);
			assertThat(request.status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
		}

		@Test
		void anAdminCannotBypassTheirOwnRequest() {
			ApprovalRequest request = submit(new All(), approvers(2));

			assertViolation(() -> request.bypass(requester, "I am also an admin", NOW), Violation.OWN_REQUEST);
		}

		@Test
		void anAdminCannotRejectTheirOwnRequestAlone() {
			ApprovalRequest request = submit(new All(), approvers(2));
			request.pullEvents();

			assertViolation(() -> request.rejectAsAdmin(requester, "I am also an admin", NOW), Violation.OWN_REQUEST);
			assertThat(request.status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
			assertThat(request.pullEvents()).isEmpty();
		}

		@Test
		void bypassAfterTheDeadlineIsRefused() {
			ApprovalRequest request = submit(new All(), approvers(2));

			assertViolation(() -> request.bypass(admin, "Late", NOW.plus(ONE_HOUR)), Violation.DEADLINE_PASSED);
		}

		@Test
		void adminCanRejectAloneWithAReason() {
			ApprovalRequest request = submit(new Count(1), approvers(3));

			assertViolation(() -> request.rejectAsAdmin(admin, "", NOW), Violation.REASON_REQUIRED);

			request.rejectAsAdmin(admin, "Suspicious order", NOW);

			assertThat(request.status()).isEqualTo(ApprovalStatus.REJECTED);
			assertThat(request.pullEvents()).singleElement().isInstanceOfSatisfying(ApprovalRejected.class, e -> {
				assertThat(e.rejectedByAdmin()).isEqualTo(admin);
				assertThat(e.reason()).isEqualTo("Suspicious order");
			});
		}
	}

	/**
	 * The checks of a decision that no code can change, which the engine runs before it checks a code (R40) and the
	 * decision runs again: they fail as the decision would, and change nothing when they pass.
	 */
	@Nested
	class ChecksBeforeTheCode {

		@Test
		void anApprovalIsCheckedAsItWouldBeMade() {
			List<UserId> a = approvers(3);
			ApprovalRequest request = submit(new Count(2), a);
			request.reject(a.get(0), NOW);
			request.pullEvents();

			assertViolation(() -> request.requireDecidableBy(requester, NOW), Violation.OWN_REQUEST);
			assertViolation(() -> request.requireDecidableBy(UserId.random(), NOW), Violation.NOT_ELIGIBLE);
			assertViolation(() -> request.requireDecidableBy(a.get(0), NOW), Violation.ALREADY_DECIDED);
			assertViolation(() -> request.requireDecidableBy(a.get(1), NOW.plus(ONE_HOUR)), Violation.DEADLINE_PASSED);

			request.requireDecidableBy(a.get(1), NOW);

			assertThat(request.status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
			assertThat(request.votes()).hasSize(1);
			assertThat(request.pullEvents()).isEmpty();
		}

		@Test
		void aBypassIsCheckedAsItWouldBeMade() {
			ApprovalRequest request = submit(new All(), approvers(2));

			assertViolation(() -> request.requireBypassableBy(admin, " ", NOW), Violation.REASON_REQUIRED);
			assertViolation(() -> request.requireBypassableBy(requester, "Own", NOW), Violation.OWN_REQUEST);
			assertViolation(() -> request.requireBypassableBy(admin, "Late", NOW.plus(ONE_HOUR)),
					Violation.DEADLINE_PASSED);

			request.requireBypassableBy(admin, "Market closes in 5 minutes", NOW);

			assertThat(request.status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
			assertThat(request.pullEvents()).isEmpty();
		}

		@Test
		void aSettledRequestIsNotPendingForEither() {
			List<UserId> a = approvers(2);
			ApprovalRequest request = submit(new Count(1), a);
			request.approve(a.get(0), NOW);

			assertViolation(() -> request.requireDecidableBy(a.get(1), NOW), Violation.NOT_PENDING);
			assertViolation(() -> request.requireBypassableBy(admin, "Late", NOW), Violation.NOT_PENDING);
		}
	}

	@Nested
	class Cancellation {

		@Test
		void requesterCanCancelWhilePending() {
			ApprovalRequest request = submit(new Count(1), approvers(2));

			request.cancel(requester, NOW);

			assertThat(request.status()).isEqualTo(ApprovalStatus.CANCELLED);
			assertThat(request.pullEvents()).singleElement().isInstanceOfSatisfying(ApprovalCancelled.class,
					e -> assertThat(e.cancelledBy()).isEqualTo(requester));
		}

		@Test
		void nobodyElseCanCancel() {
			ApprovalRequest request = submit(new Count(1), approvers(2));

			assertViolation(() -> request.cancel(admin, NOW), Violation.NOT_REQUESTER);
		}

		@Test
		void aRequestCannotBeCancelledOnceItsDeadlineHasPassed() {
			ApprovalRequest request = submit(new Count(1), approvers(2));
			request.pullEvents();

			assertViolation(() -> request.cancel(requester, request.deadline()), Violation.DEADLINE_PASSED);
			assertViolation(() -> request.cancel(requester, request.deadline().plusSeconds(1)),
					Violation.DEADLINE_PASSED);
			assertThat(request.status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
			assertThat(request.pullEvents()).isEmpty();
		}

		@Test
		void aDecidedRequestCannotBeCancelled() {
			List<UserId> a = approvers(2);
			ApprovalRequest request = submit(new Count(1), a);
			request.approve(a.get(0), NOW);

			assertViolation(() -> request.cancel(requester, NOW), Violation.NOT_PENDING);
		}
	}
}

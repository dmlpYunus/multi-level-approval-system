package io.github.dmlpyunus.approvalsystem.expenses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalGranted;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalStatus;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.events.ApplicationModuleListener;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The example of the README's "Using the engine in another domain": expense claims go through the engine like trade
 * orders and are paid once approved, with nothing but the engine's public API. Keep the two the same.
 */
@SpringBootTest
@Import({ TestcontainersConfiguration.class, ExpenseClaimTests.ExpenseClaims.class, ExpenseClaimTests.Payments.class })
class ExpenseClaimTests {

	@Autowired ApprovalService approvals;
	@Autowired ExpenseClaims claims;
	@Autowired Payments payments;

	@Test
	void aClaimIsPaidOnceTheEngineGrantsIt() {
		String claimId = UUID.randomUUID().toString();
		RequestId request = claims.submit(claimId, new UserId(DemoUsers.TRADER));

		// level 3 needs two approvals
		approvals.approve(request, new UserId(DemoUsers.APPROVER_LEVEL_3));
		approvals.approve(request, new UserId(DemoUsers.APPROVER_LEVEL_4));

		await().atMost(Duration.ofSeconds(10)).until(() -> payments.paid().contains(claimId));
	}

	@Test
	void aClaimStillWaitingIsNotPaid() {
		String claimId = UUID.randomUUID().toString();
		RequestId request = claims.submit(claimId, new UserId(DemoUsers.TRADER));

		approvals.approve(request, new UserId(DemoUsers.APPROVER_LEVEL_3));

		assertThat(approvals.statusOf(request)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
		assertThat(payments.paid()).doesNotContain(claimId);
	}

	static class ExpenseClaims {

		private final ApprovalService approvals;
		private final Payments payments;

		ExpenseClaims(ApprovalService approvals, Payments payments) {
			this.approvals = approvals;
			this.payments = payments;
		}

		// 1. Ask for approval
		RequestId submit(String claimId, UserId requester) {
			return approvals.submit(
					SubjectRef.of("expense-claim", claimId),
					3,                            // the severity level, decided by your domain
					requester,
					"Expense claim " + claimId);  // what approvers see in their queue
		}

		// 2. React to the outcome
		@ApplicationModuleListener
		void on(ApprovalGranted event) {
			if (event.subject().type().equals("expense-claim")) {
				payments.pay(event.subject().id());
			}
		}
	}

	static class Payments {

		private final Set<String> paid = ConcurrentHashMap.newKeySet();

		void pay(String claimId) {
			paid.add(claimId);
		}

		Set<String> paid() {
			return paid;
		}
	}
}

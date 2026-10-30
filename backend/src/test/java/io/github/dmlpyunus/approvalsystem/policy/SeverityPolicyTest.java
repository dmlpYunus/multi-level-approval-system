package io.github.dmlpyunus.approvalsystem.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalPolicy;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule;
import org.junit.jupiter.api.Test;

import java.time.Duration;

class SeverityPolicyTest {

	static final ApprovalPolicy TWO_APPROVALS = new ApprovalPolicy(new QuorumRule.Count(2), Duration.ofMinutes(30), true, false);

	@Test
	void keepsThePolicyItWasGiven() {
		SeverityPolicy policy = new SeverityPolicy(3, "Medium", TWO_APPROVALS);

		assertThat(policy.toApprovalPolicy()).isEqualTo(TWO_APPROVALS);
	}

	@Test
	void levelZeroMustPassWithoutApproval() {
		assertThatIllegalArgumentException().isThrownBy(() -> new SeverityPolicy(0, "Auto", TWO_APPROVALS));
	}

	@Test
	void levelZeroAcceptsTheAutomaticRule() {
		ApprovalPolicy auto = new ApprovalPolicy(new QuorumRule.Auto(), Duration.ZERO, false, false);

		assertThat(new SeverityPolicy(0, "Auto", auto).toApprovalPolicy()).isEqualTo(auto);
	}

	@Test
	void levelsCannotBeNegative() {
		assertThatIllegalArgumentException().isThrownBy(() -> new SeverityPolicy(-1, "Below zero", TWO_APPROVALS));
	}
}

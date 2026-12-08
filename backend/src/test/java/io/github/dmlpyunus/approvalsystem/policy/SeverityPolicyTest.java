package io.github.dmlpyunus.approvalsystem.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalPolicy;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

class SeverityPolicyTest {

	static final ApprovalPolicy TWO_APPROVALS = new ApprovalPolicy(new QuorumRule.Count(2), Duration.ofMinutes(30), true,
			false);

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

	@Test
	void changeSaysWhatChangedBeforeAndAfterInTheOrderOfTheFields() {
		SeverityPolicy policy = new SeverityPolicy(3, "Medium", TWO_APPROVALS);
		ApprovalPolicy other = new ApprovalPolicy(new QuorumRule.Count(3), Duration.ofMinutes(20), false, true);

		List<Change> changes = policy.change(other);

		assertThat(changes).containsExactly(new Change("quorum", "COUNT 2", "COUNT 3"),
				new Change("timeoutSeconds", "1800", "1200"), new Change("otpRequired", "true", "false"),
				new Change("smsEnabled", "false", "true"));
		assertThat(policy.toApprovalPolicy()).isEqualTo(other);
	}

	@Test
	void changeWritesEachKindOfQuorumAsText() {
		SeverityPolicy policy = new SeverityPolicy(3, "Medium", TWO_APPROVALS);

		assertThat(policy.change(asking(new QuorumRule.Majority())))
			.containsExactly(new Change("quorum", "COUNT 2", "MAJORITY"));
		assertThat(policy.change(asking(new QuorumRule.All()))).containsExactly(new Change("quorum", "MAJORITY", "ALL"));
		assertThat(policy.change(asking(new QuorumRule.Count(1)))).containsExactly(new Change("quorum", "ALL", "COUNT 1"));
		assertThat(policy.change(asking(new QuorumRule.Count(4))))
			.containsExactly(new Change("quorum", "COUNT 1", "COUNT 4"));
		assertThat(policy.toApprovalPolicy().quorum()).isEqualTo(new QuorumRule.Count(4));
	}

	@Test
	void changeNamesOnlyTheFieldsThatChanged() {
		SeverityPolicy policy = new SeverityPolicy(3, "Medium", TWO_APPROVALS);

		assertThat(policy.change(new ApprovalPolicy(new QuorumRule.Count(2), Duration.ofMinutes(30), true, true)))
			.containsExactly(new Change("smsEnabled", "false", "true"));
		assertThat(policy.change(new ApprovalPolicy(new QuorumRule.Count(2), Duration.ofSeconds(90), true, true)))
			.containsExactly(new Change("timeoutSeconds", "1800", "90"));
	}

	@Test
	void changingToTheSamePolicyChangesNothing() {
		SeverityPolicy policy = new SeverityPolicy(3, "Medium", TWO_APPROVALS);

		assertThat(policy.change(TWO_APPROVALS)).isEmpty();
		assertThat(policy.toApprovalPolicy()).isEqualTo(TWO_APPROVALS);
	}

	@Test
	void levelZeroCannotChange() {
		ApprovalPolicy auto = new ApprovalPolicy(new QuorumRule.Auto(), Duration.ZERO, false, false);
		SeverityPolicy policy = new SeverityPolicy(0, "Auto", auto);

		assertThatThrownBy(() -> policy.change(TWO_APPROVALS)).isInstanceOf(FixedLevel.class)
			.hasMessage("Level 0 always passes without approval.");
		assertThatThrownBy(() -> policy.change(auto)).isInstanceOf(FixedLevel.class);
		assertThat(policy.toApprovalPolicy()).isEqualTo(auto);
	}

	@Test
	void aLevelAboveZeroCannotPassWithoutApproval() {
		SeverityPolicy policy = new SeverityPolicy(3, "Medium", TWO_APPROVALS);

		assertThatIllegalArgumentException().isThrownBy(() -> policy.change(asking(new QuorumRule.Auto())))
			.withMessage("Only level 0 passes without approval.");
		assertThat(policy.toApprovalPolicy()).isEqualTo(TWO_APPROVALS);
	}

	/** The policy of {@link #TWO_APPROVALS}, with another quorum. */
	private static ApprovalPolicy asking(QuorumRule quorum) {
		return new ApprovalPolicy(quorum, TWO_APPROVALS.timeout(), TWO_APPROVALS.otpRequired(), TWO_APPROVALS.smsEnabled());
	}
}

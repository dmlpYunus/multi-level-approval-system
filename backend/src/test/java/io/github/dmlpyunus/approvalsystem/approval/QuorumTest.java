package io.github.dmlpyunus.approvalsystem.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.dmlpyunus.approvalsystem.approval.QuorumRule.All;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule.Auto;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule.Count;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule.Majority;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

/** Required approvals, see docs/business-rules.md section 3. */
class QuorumTest {

	static Stream<Arguments> requiredApprovals() {
		return Stream.of(
				// rule,           E, expected R, reduced
				Arguments.of(new Count(2), 5, 2, false),
				Arguments.of(new Count(3), 3, 3, false),
				Arguments.of(new Count(3), 2, 2, true),   // fallback: majority of 2
				Arguments.of(new Count(5), 4, 3, true),   // fallback: majority of 4
				Arguments.of(new Count(4), 1, 1, true),   // fallback: majority of 1
				Arguments.of(new Majority(), 1, 1, false),
				Arguments.of(new Majority(), 4, 3, false),
				Arguments.of(new Majority(), 5, 3, false),
				Arguments.of(new All(), 3, 3, false));
	}

	@ParameterizedTest(name = "{0} with {1} eligible approvers needs {2}")
	@MethodSource
	void requiredApprovals(QuorumRule rule, int eligible, int required, boolean reduced) {
		Quorum quorum = Quorum.resolve(rule, eligible);

		assertThat(quorum.required()).isEqualTo(required);
		assertThat(quorum.reduced()).isEqualTo(reduced);
		assertThat(quorum.automatic()).isFalse();
		assertThat(quorum.adminOnly()).isFalse();
	}

	@Test
	void autoNeedsNoApprovalEvenWithApproversAvailable() {
		Quorum quorum = Quorum.resolve(new Auto(), 5);

		assertThat(quorum.automatic()).isTrue();
		assertThat(quorum.required()).isZero();
		assertThat(quorum.adminOnly()).isFalse();
	}

	@Test
	void autoNeedsNoApprovalWithoutApprovers() {
		Quorum quorum = Quorum.resolve(new Auto(), 0);

		assertThat(quorum.automatic()).isTrue();
		assertThat(quorum.adminOnly()).isFalse();
	}

	@ParameterizedTest
	@MethodSource("nonAutomaticRules")
	void withoutEligibleApproversOnlyAnAdminCanDecide(QuorumRule rule) {
		Quorum quorum = Quorum.resolve(rule, 0);

		assertThat(quorum.adminOnly()).isTrue();
		assertThat(quorum.automatic()).isFalse();
	}

	static Stream<QuorumRule> nonAutomaticRules() {
		return Stream.of(new Count(2), new Majority(), new All());
	}

	@Test
	void countMustAskForAtLeastOneApproval() {
		assertThatIllegalArgumentException().isThrownBy(() -> new Count(0));
	}
}

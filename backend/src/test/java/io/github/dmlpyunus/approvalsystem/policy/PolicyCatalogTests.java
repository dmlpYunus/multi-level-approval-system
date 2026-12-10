package io.github.dmlpyunus.approvalsystem.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalPolicy;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalPolicyProvider;
import io.github.dmlpyunus.approvalsystem.approval.CodeVerdict;
import io.github.dmlpyunus.approvalsystem.approval.CodeVerifier;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;

import java.time.Duration;

/** The default policies seeded by the migrations, see docs/business-rules.md section 10. */
@ApplicationModuleTest
@Import({ TestcontainersConfiguration.class, PolicyCatalogTests.NoCodes.class })
class PolicyCatalogTests {

	@Autowired ApprovalPolicyProvider policies;

	@Test
	void levelZeroPassesAutomatically() {
		assertThat(policies.policyFor(0).quorum()).isInstanceOf(QuorumRule.Auto.class);
	}

	@Test
	void mediumLevelNeedsTwoApprovalsInThirtyMinutes() {
		assertThat(policies.policyFor(3))
			.isEqualTo(new ApprovalPolicy(new QuorumRule.Count(2), Duration.ofMinutes(30), false, false));
	}

	@Test
	void criticalLevelNeedsEveryoneQuicklyWithCodeAndSms() {
		assertThat(policies.policyFor(5))
			.isEqualTo(new ApprovalPolicy(new QuorumRule.All(), Duration.ofMinutes(10), true, true));
	}

	@Test
	void levelsWithoutAPolicyAreRejected() {
		assertThatIllegalArgumentException().isThrownBy(() -> policies.policyFor(6));
	}

	/**
	 * The policy module is started alone, without identity, which checks the codes of people that a change of a rule
	 * asks for: here no code is accepted.
	 */
	@TestConfiguration(proxyBeanMethods = false)
	static class NoCodes {

		@Bean
		CodeVerifier codeVerifier() {
			return (user, code) -> CodeVerdict.REFUSED;
		}
	}
}

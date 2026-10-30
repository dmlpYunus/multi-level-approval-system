package io.github.dmlpyunus.approvalsystem.policy;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalPolicy;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalPolicyProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Serves the stored severity policies to the approval engine. */
@Component
@Transactional(readOnly = true)
class PolicyCatalog implements ApprovalPolicyProvider {

	private final SeverityPolicyRepository policies;

	PolicyCatalog(SeverityPolicyRepository policies) {
		this.policies = policies;
	}

	@Override
	public ApprovalPolicy policyFor(int level) {
		return policies.findById(level)
			.map(SeverityPolicy::toApprovalPolicy)
			.orElseThrow(() -> new IllegalArgumentException("No policy for severity level " + level));
	}
}

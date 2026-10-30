package io.github.dmlpyunus.approvalsystem.approval;

/** Tells the engine the policy of a severity level. Implemented outside the engine, for example by the policy module. */
public interface ApprovalPolicyProvider {

	/** @throws IllegalArgumentException when there is no policy for {@code level} */
	ApprovalPolicy policyFor(int level);
}

package io.github.dmlpyunus.approvalsystem.policy;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalPolicy;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.Duration;

/**
 * The rule an admin gives a level: how many approvals it needs, how long approvers have, in seconds, from 1 minute to
 * 24 hours, and whether approving asks for a code and an SMS is sent. Every part is given each time, the code and the
 * SMS included, so that a body that leaves one out is refused instead of switching it off. A number of approvals is at
 * least 1, and a level above 0 always asks for approvals, so the rule is never {@code AUTO}.
 */
record PolicyChange(
		@NotNull QuorumRule quorum,
		@Min(60) @Max(86_400) long timeoutSeconds,
		@NotNull Boolean otpRequired,
		@NotNull Boolean smsEnabled) {

	ApprovalPolicy toApprovalPolicy() {
		return new ApprovalPolicy(quorum, Duration.ofSeconds(timeoutSeconds), otpRequired, smsEnabled);
	}
}

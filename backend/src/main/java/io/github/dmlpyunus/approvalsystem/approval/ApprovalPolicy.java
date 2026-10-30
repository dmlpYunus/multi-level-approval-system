package io.github.dmlpyunus.approvalsystem.approval;

import java.time.Duration;
import java.util.Objects;

/**
 * The policy of one severity level, as it applies to a single request.
 * A copy is kept with every request, so later policy changes do not affect it.
 */
public record ApprovalPolicy(QuorumRule quorum, Duration timeout, boolean otpRequired, boolean smsEnabled) {

	public ApprovalPolicy {
		Objects.requireNonNull(quorum, "quorum");
		Objects.requireNonNull(timeout, "timeout");
		if (!(quorum instanceof QuorumRule.Auto) && (timeout.isZero() || timeout.isNegative())) {
			throw new IllegalArgumentException("timeout must be positive");
		}
	}
}

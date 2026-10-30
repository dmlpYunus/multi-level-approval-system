package io.github.dmlpyunus.approvalsystem.policy;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalPolicy;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.util.Objects;

/** The editable policy of one severity level. */
@Entity
@Table(name = "severity_policy")
class SeverityPolicy {

	enum RuleKind {
		AUTO, COUNT, MAJORITY, ALL
	}

	@Id
	private int level;

	private String name;

	@Enumerated(EnumType.STRING)
	private RuleKind quorumRule;

	private Integer quorumRuleCount;

	private long timeoutSeconds;

	private boolean otpRequired;

	private boolean smsEnabled;

	protected SeverityPolicy() {
		// for JPA
	}

	SeverityPolicy(int level, String name, ApprovalPolicy policy) {
		if (level < 0) {
			throw new IllegalArgumentException("level must not be negative");
		}
		if (level == 0 && !(policy.quorum() instanceof QuorumRule.Auto)) {
			throw new IllegalArgumentException("Level 0 passes without approval: its quorum must be AUTO");
		}
		this.level = level;
		this.name = Objects.requireNonNull(name, "name");
		this.quorumRule = switch (policy.quorum()) {
			case QuorumRule.Auto auto -> RuleKind.AUTO;
			case QuorumRule.Count count -> RuleKind.COUNT;
			case QuorumRule.Majority majority -> RuleKind.MAJORITY;
			case QuorumRule.All all -> RuleKind.ALL;
		};
		this.quorumRuleCount = policy.quorum() instanceof QuorumRule.Count count ? count.approvals() : null;
		this.timeoutSeconds = policy.timeout().toSeconds();
		this.otpRequired = policy.otpRequired();
		this.smsEnabled = policy.smsEnabled();
	}

	int level() {
		return level;
	}

	String name() {
		return name;
	}

	ApprovalPolicy toApprovalPolicy() {
		QuorumRule rule = switch (quorumRule) {
			case AUTO -> new QuorumRule.Auto();
			case COUNT -> new QuorumRule.Count(quorumRuleCount);
			case MAJORITY -> new QuorumRule.Majority();
			case ALL -> new QuorumRule.All();
		};
		return new ApprovalPolicy(rule, Duration.ofSeconds(timeoutSeconds), otpRequired, smsEnabled);
	}
}

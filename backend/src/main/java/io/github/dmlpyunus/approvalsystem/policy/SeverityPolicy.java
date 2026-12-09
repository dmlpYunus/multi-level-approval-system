package io.github.dmlpyunus.approvalsystem.policy;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalPolicy;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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
		apply(policy);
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

	PolicyView view() {
		return new PolicyView(level, name, toApprovalPolicy());
	}

	/**
	 * Fails unless the level may be given the rule {@code policy}, which {@link #change} checks first: level 0 always
	 * passes without approval and stays as it is, and no other level passes without approval.
	 *
	 * @throws FixedLevel for level 0, which always passes without approval
	 * @throws IllegalArgumentException for a rule that passes without approval, on any other level
	 */
	void requireChangeableTo(ApprovalPolicy policy) {
		if (level == 0) {
			throw new FixedLevel();
		}
		if (policy.quorum() instanceof QuorumRule.Auto) {
			throw new IllegalArgumentException("Only level 0 passes without approval.");
		}
	}

	/**
	 * Gives the level the rule {@code policy} asks for, and says what that changed: a {@link Change} for each of
	 * {@code quorum}, {@code timeoutSeconds}, {@code otpRequired} and {@code smsEnabled} that is not what it was, in that
	 * order, with the values as text ({@code COUNT 2}, {@code MAJORITY}, {@code ALL}). It is empty when nothing changed.
	 *
	 * @throws FixedLevel for level 0, which always passes without approval
	 * @throws IllegalArgumentException for a rule that passes without approval, on any other level
	 */
	List<Change> change(ApprovalPolicy policy) {
		requireChangeableTo(policy);
		ApprovalPolicy before = toApprovalPolicy();
		apply(policy);
		List<Change> changes = new ArrayList<>();
		changed(changes, "quorum", text(before.quorum()), text(policy.quorum()));
		changed(changes, "timeoutSeconds", String.valueOf(before.timeout().toSeconds()),
				String.valueOf(policy.timeout().toSeconds()));
		changed(changes, "otpRequired", String.valueOf(before.otpRequired()), String.valueOf(policy.otpRequired()));
		changed(changes, "smsEnabled", String.valueOf(before.smsEnabled()), String.valueOf(policy.smsEnabled()));
		return changes;
	}

	/** Takes over the rule, the time limit, the code and the SMS of {@code policy}. */
	private void apply(ApprovalPolicy policy) {
		this.quorumRule = switch (policy.quorum()) {
			case QuorumRule.Auto _ -> RuleKind.AUTO;
			case QuorumRule.Count _ -> RuleKind.COUNT;
			case QuorumRule.Majority _ -> RuleKind.MAJORITY;
			case QuorumRule.All _ -> RuleKind.ALL;
		};
		this.quorumRuleCount = policy.quorum() instanceof QuorumRule.Count count ? count.approvals() : null;
		this.timeoutSeconds = policy.timeout().toSeconds();
		this.otpRequired = policy.otpRequired();
		this.smsEnabled = policy.smsEnabled();
	}

	private static void changed(List<Change> changes, String field, String before, String after) {
		if (!before.equals(after)) {
			changes.add(new Change(field, before, after));
		}
	}

	private static String text(QuorumRule quorum) {
		return switch (quorum) {
			case QuorumRule.Auto _ -> "AUTO";
			case QuorumRule.Count count -> "COUNT " + count.approvals();
			case QuorumRule.Majority _ -> "MAJORITY";
			case QuorumRule.All _ -> "ALL";
		};
	}
}

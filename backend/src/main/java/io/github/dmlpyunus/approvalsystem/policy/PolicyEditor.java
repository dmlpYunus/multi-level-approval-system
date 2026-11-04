package io.github.dmlpyunus.approvalsystem.policy;

import io.github.dmlpyunus.approvalsystem.audit.AdminChange;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Target;
import io.github.dmlpyunus.approvalsystem.audit.AuditAction;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * Changes the rule of a level. Requests that wait keep the policy they were made under, so a new rule applies to the
 * requests made after it.
 */
@Service
@Transactional
class PolicyEditor {

	private final SeverityPolicyRepository policies;
	private final ApplicationEventPublisher events;
	private final Clock clock;

	PolicyEditor(SeverityPolicyRepository policies, ApplicationEventPublisher events, Clock clock) {
		this.policies = policies;
		this.events = events;
		this.clock = clock;
	}

	/**
	 * Gives level {@code level} the rule {@code change} asks for, on behalf of the admin {@code adminId}, and returns
	 * the level as it is now. What changed goes to the audit trail, which records it in this transaction; a rule the
	 * level already has is no change, and records nothing. The level is locked from the moment it is read until the
	 * commit, so admins who save the same level at the same moment take turns, and the trail shows what each one
	 * replaced.
	 *
	 * @throws UnknownLevel when no policy has this level
	 * @throws FixedLevel for level 0
	 */
	PolicyView change(UUID adminId, int level, PolicyChange change) {
		SeverityPolicy policy = policies.findForUpdateByLevel(level).orElseThrow(() -> new UnknownLevel(level));
		List<Change> changes = policy.change(change.toApprovalPolicy());
		PolicyView changed = policy.view();
		if (!changes.isEmpty()) {
			// last: the trail holds its lock until this transaction commits
			events.publishEvent(new AdminChange(adminId, AuditAction.RULE_CHANGED,
					new Target("level", String.valueOf(level), policy.name()), changes, clock.instant()));
		}
		return changed;
	}
}

package io.github.dmlpyunus.approvalsystem.policy;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalRuleViolation;
import io.github.dmlpyunus.approvalsystem.approval.CodeVerifier;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Target;
import io.github.dmlpyunus.approvalsystem.audit.AuditAction;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * Changes the rule of a level. Requests that wait keep the policy they were made under, so a new rule applies to the
 * requests made after it.
 * <p>
 * A change asks for the one-time code of the admin who makes it: a stolen password alone does not weaken a level. It
 * runs in three steps that share no transaction, as a decision of the engine that asks for a code does. First what the
 * change can be refused for without the code is checked, a level that is not there, level 0 and a rule that passes
 * without approval, so that the code is neither used up nor counted for a change that is bound to fail. Then the code
 * is checked, in the transaction of its own that the verifier opens, so that a wrong attempt stays counted. Last the
 * rule is changed, in a new transaction that checks again.
 */
@Service
@Transactional
class PolicyEditor {

	private final SeverityPolicyRepository policies;
	private final CodeVerifier codes;
	private final TransactionTemplate transactions;
	private final ApplicationEventPublisher events;
	private final Clock clock;

	PolicyEditor(SeverityPolicyRepository policies, CodeVerifier codes, TransactionTemplate transactions,
			ApplicationEventPublisher events, Clock clock) {
		this.policies = policies;
		this.codes = codes;
		this.transactions = transactions;
		this.events = events;
		this.clock = clock;
	}

	/**
	 * Gives level {@code level} the rule {@code change} asks for, on behalf of the admin {@code adminId}, as
	 * {@link #change(UUID, int, PolicyChange)} does, once the admin's one-time {@code code} is accepted. The steps are
	 * the ones of the class comment. Opens transactions of its own, so call it outside one: a transaction of the caller
	 * is suspended, not joined.
	 *
	 * @throws UnknownLevel when no policy has this level
	 * @throws FixedLevel for level 0
	 * @throws IllegalArgumentException for a rule that passes without approval
	 * @throws ApprovalRuleViolation when the code is not accepted, see {@link CodeVerifier#requireAccepted}
	 */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	PolicyView change(UUID adminId, int level, PolicyChange change, String code) {
		transactions.executeWithoutResult(status -> policies.findById(level)
			.orElseThrow(() -> new UnknownLevel(level))
			.requireChangeableTo(change.toApprovalPolicy()));
		CodeVerifier.requireAccepted(codes, new UserId(adminId), code);
		return transactions.execute(status -> change(adminId, level, change));
	}

	/**
	 * Gives level {@code level} the rule {@code change} asks for, on behalf of the admin {@code adminId}, in the caller's
	 * transaction where there is one, and returns the level as it is now. It asks for no code: it is the last step of
	 * {@link #change(UUID, int, PolicyChange, String)}, which an admin's call comes through. What changed goes to the
	 * audit trail, which records it in this transaction; a rule the level already has is no change, and records nothing.
	 * The level is locked from the moment it is read until the commit, so admins who save the same level at the same
	 * moment take turns, and the trail shows what each one replaced.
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

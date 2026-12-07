package io.github.dmlpyunus.approvalsystem.audit;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records each change an admin made, and each account event, as the module that made it publishes it, inside that module's transaction, the
 * way {@link EngineEventsRecorder} records the engine's events: the change and its audit entry are committed
 * together or not at all.
 */
@Component
class AdminChangesRecorder {

	private final AuditTrail trail;

	AdminChangesRecorder(AuditTrail trail) {
		this.trail = trail;
	}

	/**
	 * Takes part in the publisher's transaction, and in no other: a change published outside one is refused with an
	 * {@link org.springframework.transaction.IllegalTransactionStateException}, where the trail would otherwise open a
	 * transaction of its own and commit the entry whatever became of the change.
	 */
	@EventListener
	@Transactional(propagation = Propagation.MANDATORY)
	void on(AdminChange event) {
		trail.append(AuditFact.adminChange(event));
	}

	/** Records an account event in the same way, and under the same refusal of a publisher without a transaction. */
	@EventListener
	@Transactional(propagation = Propagation.MANDATORY)
	void on(AccountEvent event) {
		trail.append(AuditFact.accountEvent(event));
	}
}

package io.github.dmlpyunus.approvalsystem.audit;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Records each change an admin made as the module that made it publishes it, inside that module's transaction, the
 * way {@link EngineEventsRecorder} records the engine's events: the change and its audit entry are committed
 * together or not at all.
 */
@Component
class AdminChangesRecorder {

	private final AuditTrail trail;

	AdminChangesRecorder(AuditTrail trail) {
		this.trail = trail;
	}

	@EventListener
	void on(AdminChange event) {
		trail.append(AuditFact.adminChange(event));
	}
}

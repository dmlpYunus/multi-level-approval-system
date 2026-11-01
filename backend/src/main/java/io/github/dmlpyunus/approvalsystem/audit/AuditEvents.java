package io.github.dmlpyunus.approvalsystem.audit;

import java.util.UUID;

/** Events published by the audit trail. */
public final class AuditEvents {

	private AuditEvents() {
	}

	/** An entry joined the trail. */
	public record EntryAppended(long seq, UUID requestId) {
	}
}

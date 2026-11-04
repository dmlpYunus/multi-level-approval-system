package io.github.dmlpyunus.approvalsystem.audit;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A change an admin made to a user, a connected system or the rule of a level. The module that made it publishes
 * this event inside its own transaction, and the audit trail records it there: the change and its entry are committed
 * together or not at all. The entry holds the trail's lock until the commit, so publish it as the last step.
 * {@code changes} are the values before and after, in the order given, and empty for a change that has none. They
 * never hold a password, a key or any other secret.
 */
public record AdminChange(UUID actorId, AuditAction action, Target target, List<Change> changes, Instant occurredAt) {

	public AdminChange {
		// without an admin the entry would read as the engine acting on its own
		Objects.requireNonNull(actorId, "actorId");
		Objects.requireNonNull(action, "action");
		Objects.requireNonNull(target, "target");
		Objects.requireNonNull(occurredAt, "occurredAt");
		changes = List.copyOf(Objects.requireNonNull(changes, "changes"));
	}

	/**
	 * What was changed: {@code type} is {@code user}, {@code system} or {@code level}, {@code id} says which one,
	 * and {@code name} is what the admin knows it by.
	 */
	public record Target(String type, String id, String name) {
	}

	/** One value that changed. {@code before} or {@code after} is null when there was none. */
	public record Change(String field, String before, String after) {
	}
}

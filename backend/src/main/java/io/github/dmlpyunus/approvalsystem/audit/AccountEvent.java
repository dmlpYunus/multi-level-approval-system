package io.github.dmlpyunus.approvalsystem.audit;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Something that happened to an account without an admin's hand: the first admin created from the environment, an
 * admin recovered by the server's operator, a person choosing a password of their own or linking a phone, or code entry
 * closing after too many wrong codes. The module that made it publishes this event inside its own transaction, and the
 * audit trail records it there: the change and its entry are committed together or not at all. The entry holds the
 * trail's lock until the commit, so publish it as the last step. An account event never records a value: no password,
 * no key, no code.
 * <p>
 * {@code actorId} is the person themselves, or null when the server acted, where there is no admin and no person.
 */
public record AccountEvent(UUID actorId, AuditAction action, AdminChange.Target target, Instant occurredAt) {

	public AccountEvent {
		Objects.requireNonNull(action, "action");
		Objects.requireNonNull(target, "target");
		Objects.requireNonNull(occurredAt, "occurredAt");
	}
}

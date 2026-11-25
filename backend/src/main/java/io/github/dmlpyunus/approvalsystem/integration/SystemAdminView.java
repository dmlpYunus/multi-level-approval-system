package io.github.dmlpyunus.approvalsystem.integration;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

/**
 * A system as an admin sees it, closed or not: what it is called, what its requests are called in Turkish and in
 * English (either may be null), the code they are filed under, where their outcomes go (null when the system asks for
 * them instead), whether it is open and when it was connected. {@code demo} says the system is one of the demo
 * itself, which stays as shipped while the demo data is on, so that nothing is offered to change, renew, close or open
 * it. Nothing secret is in it: no key, no hash of one and no webhook secret.
 */
record SystemAdminView(UUID id, String name, String requestTypeTr, String requestTypeEn, String code,
		URI webhookUrl, boolean active, Instant createdAt, boolean demo) {

	/** @param demo whether the system is one of the demo itself, and the demo data is on */
	static SystemAdminView of(ConnectedSystem system, boolean demo) {
		return new SystemAdminView(system.id(), system.name(), system.requestTypeTr(), system.requestTypeEn(),
				system.code(), system.webhookUrl(), system.active(), system.createdAt(), demo);
	}
}

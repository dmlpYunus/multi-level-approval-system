package io.github.dmlpyunus.approvalsystem.integration;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

/**
 * A system as an admin sees it, closed or not: what it is called, what its requests are called, the code they are filed
 * under, where their outcomes go (null when the system asks for them instead), whether it is open and when it was
 * connected. Nothing secret is in it: no key, no hash of one and no webhook secret.
 */
record SystemAdminView(UUID id, String name, String requestType, String code, URI webhookUrl, boolean active,
		Instant createdAt) {

	static SystemAdminView of(ConnectedSystem system) {
		return new SystemAdminView(system.id(), system.name(), system.requestType(), system.code(), system.webhookUrl(),
				system.active(), system.createdAt());
	}
}

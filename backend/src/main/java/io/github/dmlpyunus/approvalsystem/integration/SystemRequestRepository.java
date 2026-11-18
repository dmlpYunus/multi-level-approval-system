package io.github.dmlpyunus.approvalsystem.integration;

import org.springframework.data.repository.Repository;

import java.util.Optional;
import java.util.UUID;

interface SystemRequestRepository extends Repository<SystemRequest, UUID> {

	/** Writes the row at once, so that an id another call took first fails here and not at the commit. */
	SystemRequest saveAndFlush(SystemRequest request);

	Optional<SystemRequest> findBySystemIdAndExternalId(UUID systemId, String externalId);

	/** How many requests the system has sent, whatever became of them. */
	long countBySystemId(UUID systemId);
}

package io.github.dmlpyunus.approvalsystem.integration;

import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The request a connected system sent, under its own id, and the gate's request that was opened for it. The
 * fingerprint is a hash of what was sent: a system retries after a failure whose outcome it cannot tell, and the
 * fingerprint tells that retry from another request that reuses the id.
 */
@Entity
@Table(name = "system_request")
class SystemRequest {

	@Id
	private UUID requestId;

	@SuppressWarnings("unused") // read by SystemRequestRepository.findBySystemIdAndExternalId and countBySystemId
	private UUID systemId;

	private String externalId;

	private UUID requesterId;

	private String fingerprint;

	@SuppressWarnings("unused") // kept in the row for the record
	private Instant createdAt;

	protected SystemRequest() {
		// for JPA
	}

	private SystemRequest(RequestId request, UUID systemId, String externalId, UserId requester, String fingerprint,
			Instant createdAt) {
		this.requestId = request.value();
		this.systemId = systemId;
		this.externalId = externalId;
		this.requesterId = requester.value();
		this.fingerprint = fingerprint;
		this.createdAt = createdAt;
	}

	/** Records that the gate's {@code request} was opened for the system's {@code externalId}. */
	static SystemRequest open(RequestId request, UUID systemId, String externalId, UserId requester,
			String fingerprint, Instant now) {
		Objects.requireNonNull(request, "request");
		Objects.requireNonNull(systemId, "systemId");
		Objects.requireNonNull(externalId, "externalId");
		Objects.requireNonNull(requester, "requester");
		Objects.requireNonNull(fingerprint, "fingerprint");
		Objects.requireNonNull(now, "now");
		return new SystemRequest(request, systemId, externalId, requester, fingerprint, now);
	}

	RequestId requestId() {
		return new RequestId(requestId);
	}

	/** The system's own id for the request. */
	String externalId() {
		return externalId;
	}

	/** The person the request was sent for, who cancels it on the system's behalf. */
	UserId requester() {
		return new UserId(requesterId);
	}

	String fingerprint() {
		return fingerprint;
	}
}

package io.github.dmlpyunus.approvalsystem.integration;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalStatus;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalView;
import io.github.dmlpyunus.approvalsystem.approval.Detail;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.UserLookup;
import io.github.dmlpyunus.approvalsystem.identity.UserSummary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Puts the requests of connected systems behind the gate, and answers what they ask about them. A system's requests
 * are filed under its code, with the id the system gave each: the engine's subject is {@code (code, id)}.
 */
@Service
@Transactional
public class SystemRequests {

	/** What a submission came to: the request as the system sees it, and whether this call opened it. */
	public record Submitted(SystemRequestView view, boolean created) {
	}

	private final SystemRequestRepository requests;
	private final ApprovalService approvals;
	private final UserLookup users;
	private final Clock clock;

	SystemRequests(SystemRequestRepository requests, ApprovalService approvals, UserLookup users, Clock clock) {
		this.requests = requests;
		this.approvals = approvals;
		this.users = users;
		this.clock = clock;
	}

	/**
	 * Opens the request for {@code system}, or finds it when the system sent the same id with the same content
	 * before. The row that ties the id to the gate's request is written before this returns, so when another call
	 * with the id commits first, this one fails with a {@code DataIntegrityViolationException} and the request and the
	 * audit entry it began are rolled back. The caller, outside the transaction, then asks {@link #existing}.
	 *
	 * @throws ConflictingRequest when the id was sent before with other content
	 * @throws UnprocessableRequest when {@code requestedBy} is not an active user, or the level has no policy
	 */
	public Submitted submit(SystemPrincipal system, NewRequest request) {
		String fingerprint = fingerprintOf(request);
		Optional<SystemRequest> sent = requests.findBySystemIdAndExternalId(system.id(), request.id());
		if (sent.isPresent()) {
			return new Submitted(repeat(sent.get(), fingerprint), false);
		}
		UserSummary requester = users.activeByUsername(request.requestedBy())
			.orElseThrow(() -> new UnprocessableRequest("requestedBy must be the username of an active user"));
		if (!approvals.definesLevel(request.level())) {
			throw new UnprocessableRequest("The level has no policy.");
		}
		UserId requesterId = new UserId(requester.id());
		RequestId opened = approvals.submit(new SubjectRef(system.code(), request.id()), request.level(), requesterId,
				request.title(), detailsOf(request));
		requests.saveAndFlush(SystemRequest.open(opened, system.id(), request.id(), requesterId, fingerprint,
				clock.instant()));
		return new Submitted(viewOf(request.id(), opened), true);
	}

	/**
	 * The answer to a call that lost the race to open a request: the request the other call opened, found as a retry
	 * would find it. Empty when {@code system} has no request under the id, so that the call lost no race.
	 *
	 * @throws ConflictingRequest when that request was sent with other content
	 */
	@Transactional(readOnly = true)
	public Optional<SystemRequestView> existing(SystemPrincipal system, NewRequest request) {
		return requests.findBySystemIdAndExternalId(system.id(), request.id())
			.map(sent -> repeat(sent, fingerprintOf(request)));
	}

	/** @throws UnknownSystemRequest when {@code system} sent no request with this id */
	@Transactional(readOnly = true)
	public SystemRequestView find(SystemPrincipal system, String id) {
		return viewOf(load(system, id));
	}

	/**
	 * Cancels the request on behalf of the person it was sent for.
	 *
	 * @throws UnknownSystemRequest when {@code system} sent no request with this id
	 */
	public void cancel(SystemPrincipal system, String id) {
		SystemRequest request = load(system, id);
		approvals.cancel(request.requestId(), request.requester());
	}

	/**
	 * What a request is made of, as a hash that tells a retry from another request under the same id: the SHA-256, in
	 * lower-case hex, of the JSON text {@code [level, requestedBy, title, [[label, value], ...]]}, the details in the
	 * order sent. Requests keep the fingerprints they were opened with, so this never changes.
	 */
	private static String fingerprintOf(NewRequest request) {
		List<List<String>> lines = request.details() == null ? List.of()
				: request.details().entrySet().stream().map(line -> List.of(line.getKey(), line.getValue())).toList();
		String content = JsonMapper.shared()
			.writeValueAsString(List.of(request.level(), request.requestedBy(), request.title(), lines));
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("Every Java runtime has SHA-256", e);
		}
	}

	private static List<Detail> detailsOf(NewRequest request) {
		Map<String, String> details = request.details() == null ? Map.of() : request.details();
		return details.entrySet().stream().map(line -> new Detail(line.getKey(), line.getValue())).toList();
	}

	private SystemRequestView repeat(SystemRequest sent, String fingerprint) {
		if (!sent.fingerprint().equals(fingerprint)) {
			throw new ConflictingRequest(sent.externalId());
		}
		return viewOf(sent);
	}

	private SystemRequest load(SystemPrincipal system, String id) {
		return requests.findBySystemIdAndExternalId(system.id(), id).orElseThrow(() -> new UnknownSystemRequest(id));
	}

	private SystemRequestView viewOf(SystemRequest request) {
		return viewOf(request.externalId(), request.requestId());
	}

	/** The system sees where the request stands and, while it waits, its deadline; the engine's view has more. */
	private SystemRequestView viewOf(String id, RequestId request) {
		ApprovalView approval = approvals.view(request);
		boolean pending = approval.status() == ApprovalStatus.PENDING_APPROVAL;
		return new SystemRequestView(id, request.value(), approval.status(), pending ? approval.deadline() : null);
	}
}

package io.github.dmlpyunus.approvalsystem.approval;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** The engine's entry point: submit requests, record decisions, expire what is due. */
@Service
@Transactional
public class ApprovalService {

	private final ApprovalRequestRepository requests;
	private final ApprovalPolicyProvider policies;
	private final ApproverDirectory approvers;
	private final ApplicationEventPublisher publisher;
	private final Clock clock;

	ApprovalService(ApprovalRequestRepository requests, ApprovalPolicyProvider policies, ApproverDirectory approvers,
			ApplicationEventPublisher publisher, Clock clock) {
		this.requests = requests;
		this.policies = policies;
		this.approvers = approvers;
		this.publisher = publisher;
		this.clock = clock;
	}

	public RequestId submit(SubjectRef subject, int level, UserId requester) {
		ApprovalRequest request = ApprovalRequest.submit(subject, level, requester, policies.policyFor(level),
				approvers.approversAtOrAbove(level), clock.instant());
		save(request);
		return request.id();
	}

	public void approve(RequestId id, UserId approver) {
		update(id, request -> request.approve(approver, clock.instant()));
	}

	public void reject(RequestId id, UserId approver) {
		update(id, request -> request.reject(approver, clock.instant()));
	}

	public void bypass(RequestId id, UserId admin, String reason) {
		update(id, request -> request.bypass(admin, reason, clock.instant()));
	}

	public void rejectAsAdmin(RequestId id, UserId admin, String reason) {
		update(id, request -> request.rejectAsAdmin(admin, reason, clock.instant()));
	}

	public void cancel(RequestId id, UserId requester) {
		update(id, request -> request.cancel(requester, clock.instant()));
	}

	/** Expires every pending request whose deadline has passed. Returns the expired ids. */
	public List<RequestId> expireDue() {
		Instant now = clock.instant();
		List<RequestId> expired = new ArrayList<>();
		for (ApprovalRequest request : requests.findByStatusAndDeadlineLessThanEqual(ApprovalStatus.PENDING_APPROVAL, now)) {
			if (request.expireIfDue(now)) {
				save(request);
				expired.add(request.id());
			}
		}
		return expired;
	}

	@Transactional(readOnly = true)
	public ApprovalStatus statusOf(RequestId id) {
		return load(id).status();
	}

	private void update(RequestId id, Consumer<ApprovalRequest> action) {
		ApprovalRequest request = load(id);
		action.accept(request);
		save(request);
	}

	private ApprovalRequest load(RequestId id) {
		return requests.findById(id.value()).orElseThrow(() -> new UnknownApprovalRequest(id));
	}

	private void save(ApprovalRequest request) {
		requests.save(request);
		request.pullEvents().forEach(publisher::publishEvent);
	}
}

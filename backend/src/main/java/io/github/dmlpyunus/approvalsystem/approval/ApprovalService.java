package io.github.dmlpyunus.approvalsystem.approval;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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

	/** Opens a request that has a title and no details. */
	public RequestId submit(SubjectRef subject, int level, UserId requester, String title) {
		return submit(subject, level, requester, title, List.of());
	}

	/** Opens a request. Approvers read the {@code title} and, under it, the {@code details} in the order given. */
	public RequestId submit(SubjectRef subject, int level, UserId requester, String title, List<Detail> details) {
		ApprovalRequest request = ApprovalRequest.submit(subject, level, requester, title, details,
				policies.policyFor(level), approvers.approversAtOrAbove(level), clock.instant());
		save(request);
		return request.id();
	}

	public void approve(RequestId id, UserId approver) {
		approve(id, approver, null);
	}

	public void approve(RequestId id, UserId approver, String reason) {
		update(id, request -> request.approve(approver, reason, clock.instant()));
	}

	public void reject(RequestId id, UserId approver) {
		reject(id, approver, null);
	}

	public void reject(RequestId id, UserId approver, String reason) {
		update(id, request -> request.reject(approver, reason, clock.instant()));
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

	/** Pending requests that {@code approver} may still decide on, the most urgent first. */
	@Transactional(readOnly = true)
	public List<ApprovalView> pendingFor(UserId approver) {
		return requests.findPendingFor(approver.value(), clock.instant()).stream()
			.filter(request -> request.awaitsDecisionFrom(approver))
			.map(request -> view(request, approver, false))
			.toList();
	}

	/** Requests {@code approver} decided at or after {@code since}, their latest decision first, with every vote. */
	@Transactional(readOnly = true)
	public List<ApprovalView> decidedBy(UserId approver, Instant since) {
		return requests.findDecidedBy(approver.value(), since).stream()
			.sorted(Comparator.comparing((ApprovalRequest r) -> r.decisionOf(approver).decidedAt()).reversed())
			.map(request -> view(request, approver, false))
			.toList();
	}

	/** Every request with {@code status}, the most urgent first. */
	@Transactional(readOnly = true)
	public List<ApprovalView> withStatus(ApprovalStatus status) {
		return requests.findByStatusOrderByDeadline(status).stream().map(request -> view(request, null, true)).toList();
	}

	/**
	 * The requests {@code requester} opened, without any vote: the pending ones, the closest deadline first,
	 * then up to {@code settledShown} others, the latest submitted first.
	 */
	@Transactional(readOnly = true)
	public List<ApprovalView> requestedBy(UserId requester, int settledShown) {
		List<ApprovalRequest> pending = requests.findByRequesterIdAndStatusOrderByDeadline(requester.value(),
				ApprovalStatus.PENDING_APPROVAL);
		// Spring Data takes no limit below one
		List<ApprovalRequest> settled = settledShown < 1 ? List.of()
				: requests.findByRequesterIdAndStatusNotOrderBySubmittedAtDesc(requester.value(),
						ApprovalStatus.PENDING_APPROVAL, Limit.of(settledShown));
		return Stream.concat(pending.stream(), settled.stream()).map(request -> view(request, null, false)).toList();
	}

	/** Whether {@code level} has a policy, so that a request can be submitted at it. */
	@Transactional(readOnly = true)
	public boolean definesLevel(int level) {
		return policies.defines(level);
	}

	/** The request without any vote, for other modules. */
	@Transactional(readOnly = true)
	public ApprovalView view(RequestId id) {
		return view(load(id), null, false);
	}

	/**
	 * The request as {@code viewer} may see it: votes once they have decided, everything for an admin.
	 * A viewer who is not an admin does not find a request they made themselves.
	 *
	 * @throws UnknownApprovalRequest when there is no such request, or {@code viewer} made it and is not an admin
	 */
	@Transactional(readOnly = true)
	public ApprovalView view(RequestId id, UserId viewer, boolean admin) {
		ApprovalRequest request = load(id);
		if (!admin && viewer != null && request.requesterId().equals(viewer.value())) {
			throw new UnknownApprovalRequest(id);
		}
		return view(request, viewer, admin);
	}

	/** Who may decide on the request, for modules that keep them informed. */
	@Transactional(readOnly = true)
	public Set<UserId> eligibleApprovers(RequestId id) {
		return load(id).eligibleApproverIds().stream().map(UserId::new).collect(Collectors.toUnmodifiableSet());
	}

	@Transactional(readOnly = true)
	public ApprovalStatus statusOf(RequestId id) {
		return load(id).status();
	}

	private static ApprovalView view(ApprovalRequest request, UserId viewer, boolean admin) {
		Quorum quorum = request.quorum();
		boolean decided = viewer != null && request.hasDecided(viewer);
		return new ApprovalView(request.id().value(), request.subject(), request.title(), request.details(),
				request.level(), request.status(), request.requesterId(), request.submittedAt(), request.deadline(),
				quorum.eligible(), quorum.required(), request.approvals(), request.rejections(), quorum.reduced(),
				quorum.adminOnly(), request.otpRequired(), decided, admin ? request.eligibleApproverIds() : null,
				admin || decided ? request.votes() : null);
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

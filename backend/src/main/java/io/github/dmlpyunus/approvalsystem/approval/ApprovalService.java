package io.github.dmlpyunus.approvalsystem.approval;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalRuleViolation.Violation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The engine's entry point: submit requests, record decisions, expire what is due. Approving where the request's
 * policy asks for a one-time code, and every bypass, take the code of the person who decides.
 */
@Service
@Transactional
public class ApprovalService {

	/** The most requests {@link #withStatus} answers. */
	static final int STATUS_LIST_SIZE = 200;

	private static final Logger log = LoggerFactory.getLogger(ApprovalService.class);

	private final ApprovalRequestRepository requests;
	private final ApprovalPolicyProvider policies;
	private final ApproverDirectory approvers;
	private final CodeVerifier codes;
	private final TransactionTemplate transactions;
	private final ApplicationEventPublisher publisher;
	private final Clock clock;

	ApprovalService(ApprovalRequestRepository requests, ApprovalPolicyProvider policies, ApproverDirectory approvers,
			CodeVerifier codes, TransactionTemplate transactions, ApplicationEventPublisher publisher, Clock clock) {
		this.requests = requests;
		this.policies = policies;
		this.approvers = approvers;
		this.codes = codes;
		this.transactions = transactions;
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

	// Approving and bypassing run without a transaction around them, see decideAfterCode. The overloads that pass no
	// code carry the same NOT_SUPPORTED: a call from another bean opens the transaction of the overload it names, and a
	// call from one overload to another does not go through the proxy.

	/**
	 * Approves where no code is asked: a request whose policy asks for one refuses this, like a missing code. Opens
	 * transactions of its own, so call it outside one: a transaction of the caller is suspended, not joined.
	 */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public void approve(RequestId id, UserId approver) {
		approve(id, approver, null);
	}

	/**
	 * Approves with a reason where no code is asked: a request whose policy asks for one refuses this too. Opens
	 * transactions of its own, so call it outside one: a transaction of the caller is suspended, not joined.
	 */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public void approve(RequestId id, UserId approver, String reason) {
		approve(id, approver, reason, null);
	}

	/**
	 * Approves, with an optional reason. Where the request's policy asks for a one-time code ({@code otpRequired}), the
	 * code is checked first and the approval is made only when it is accepted. A code that is missing or wrong fails
	 * with {@link Violation#CODE_REFUSED}, a right one that was used before with {@link Violation#CODE_USED}, and one
	 * given while code entry is closed with {@link Violation#CODE_LOCKED}. Where the policy asks for none, {@code code}
	 * is not looked at, and so is not used up or counted.
	 * <p>
	 * A decision that cannot be made, for a request that is not pending or past its deadline, or by an approver who is
	 * not eligible or has decided already, fails before the code is checked, so the code is neither used up nor counted.
	 * An accepted code is used up even when the approval then fails a rule, for example because the request was
	 * decided meanwhile.
	 * <p>
	 * Opens transactions of its own, so call it outside one: a transaction of the caller is suspended, not joined.
	 */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public void approve(RequestId id, UserId approver, String reason, String code) {
		decideAfterCode(id, approver, code, ApprovalRequest::otpRequired, ApprovalRequest.OWN_DECISION,
				request -> request.requireDecidableBy(approver, clock.instant()),
				request -> request.approve(approver, reason, clock.instant()));
	}

	public void reject(RequestId id, UserId approver) {
		reject(id, approver, null);
	}

	public void reject(RequestId id, UserId approver, String reason) {
		update(id, request -> request.reject(approver, reason, clock.instant()));
	}

	/**
	 * An admin approves alone, skipping the quorum. Every bypass asks for the admin's one-time code, whatever the
	 * request's level, and fails like {@link #approve(RequestId, UserId, String, String)} when it is not accepted.
	 * <p>
	 * Opens transactions of its own, so call it outside one: a transaction of the caller is suspended, not joined.
	 */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public void bypass(RequestId id, UserId admin, String reason, String code) {
		decideAfterCode(id, admin, code, request -> true, ApprovalRequest.OWN_BYPASS,
				request -> request.requireBypassableBy(admin, reason, clock.instant()),
				request -> request.bypass(admin, reason, clock.instant()));
	}

	public void rejectAsAdmin(RequestId id, UserId admin, String reason) {
		update(id, request -> request.rejectAsAdmin(admin, reason, clock.instant()));
	}

	public void cancel(RequestId id, UserId requester) {
		update(id, request -> request.cancel(requester, clock.instant()));
	}

	/**
	 * Expires every pending request whose deadline has passed, each in a transaction of its own, see
	 * {@link #eachOnItsOwn}. Returns the expired ids. Opens transactions of its own, so call it outside one: a
	 * transaction of the caller is suspended, not joined.
	 */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public List<RequestId> expireDue() {
		Instant now = clock.instant();
		List<RequestId> due = transactions.execute(status -> ids(
				requests.findByStatusAndDeadlineLessThanEqual(ApprovalStatus.PENDING_APPROVAL, now)));
		return eachOnItsOwn(due, id -> expire(id, now));
	}

	/**
	 * Reminds the approvers who have not decided of every pending request whose first or second reminder is due, once
	 * each, and each request in a transaction of its own, see {@link #eachOnItsOwn}. Only those requests are read, see
	 * {@link ApprovalRequestRepository#findIdsWithAReminderDue}. Returns the requests that published a reminder: one
	 * with nobody awaiting is marked, and not named. Opens transactions of its own, so call it outside one: a
	 * transaction of the caller is suspended, not joined.
	 */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public List<RequestId> remindDue() {
		Instant now = clock.instant();
		List<RequestId> due = transactions.execute(status -> requests.findIdsWithAReminderDue(now).stream()
			.map(RequestId::new)
			.toList());
		return eachOnItsOwn(due, id -> remind(id, now));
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

	/**
	 * At most {@value #STATUS_LIST_SIZE} requests with {@code status}. Pending ones are the most urgent, the closest
	 * deadline first, so that none that is about to expire is left out; the others are the newest, the latest
	 * submitted first.
	 */
	@Transactional(readOnly = true)
	public List<ApprovalView> withStatus(ApprovalStatus status) {
		Limit limit = Limit.of(STATUS_LIST_SIZE);
		List<ApprovalRequest> listed = status == ApprovalStatus.PENDING_APPROVAL
				? requests.findByStatusOrderByDeadline(status, limit)
				: requests.findByStatusOrderBySubmittedAtDesc(status, limit);
		return listed.stream().map(request -> view(request, null, true)).toList();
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

	/** Whether a request filed under {@code subjectType} is pending approval. The engine does not read the type. */
	@Transactional(readOnly = true)
	public boolean anyPending(String subjectType) {
		return requests.existsBySubjectTypeAndStatus(subjectType, ApprovalStatus.PENDING_APPROVAL);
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
	 * A viewer who is not an admin finds only a request they may decide on, or decided on, and not one they made
	 * themselves. Any other request answers as one that does not exist, so that an id tells nothing.
	 *
	 * @throws UnknownApprovalRequest when there is no such request, or {@code viewer} is not an admin and made it, was
	 *         never among its eligible approvers and has not decided on it
	 */
	@Transactional(readOnly = true)
	public ApprovalView view(RequestId id, UserId viewer, boolean admin) {
		ApprovalRequest request = load(id);
		if (!admin && (viewer == null || request.requesterId().equals(viewer.value())
				|| !(request.eligibleApproverIds().contains(viewer.value()) || request.hasDecided(viewer)))) {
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

	/**
	 * Makes a decision that may ask for the deciding person's code, in three steps that share no transaction, so that a
	 * decision never holds one database connection while it waits for another. First the request is read, in a
	 * transaction that ends there: it says whether a code is asked, and a request that does not exist is reported
	 * before a code is used up. Then the code is checked, in the transaction of its own that the verifier opens, so that
	 * a wrong attempt stays counted whatever happens to the decision. Last the decision is made, in a new transaction
	 * that loads the request again; its version guards it against a decision made at the same moment.
	 * <p>
	 * The person who made the request is refused in the first step, with {@code ownRequest} as the reason: nobody
	 * decides on their own request, with a code or without one, so no code is asked for, counted or used up, and the
	 * request never comes to a decision unchecked. The request refuses them as well, and that stays.
	 * <p>
	 * The first step runs {@code decidable} too, the checks of the decision that no code can change: a decision that is
	 * bound to fail, for a request that is not pending or is past its deadline, or for a person who may not make it,
	 * fails there as it would in the last step, and no code is used up or counted for it. The last step runs them again:
	 * what was true when the request was read may not be by then, and a code that was accepted in between stays used.
	 */
	private void decideAfterCode(RequestId id, UserId person, String code, Predicate<ApprovalRequest> asksForCode,
			String ownRequest, Consumer<ApprovalRequest> decidable, Consumer<ApprovalRequest> decision) {
		ApprovalRequest request = transactions.execute(status -> {
			ApprovalRequest read = load(id);
			if (read.requesterId().equals(person.value())) {
				throw new ApprovalRuleViolation(Violation.OWN_REQUEST, ownRequest);
			}
			decidable.accept(read);
			return read;
		});
		if (asksForCode.test(request)) {
			requireAccepted(person, code);
		}
		transactions.executeWithoutResult(status -> update(id, decision));
	}

	/** Fails unless the verifier accepts the code. Anything but a plain acceptance is a refusal. */
	private void requireAccepted(UserId person, String code) {
		// no code is no attempt: the verifier counts the codes it is given, and this one was not given
		if (code == null || code.isBlank()) {
			throw new ApprovalRuleViolation(Violation.CODE_REFUSED, "A one-time code is required");
		}
		CodeVerdict verdict = codes.verify(person, code);
		if (verdict == CodeVerdict.LOCKED) {
			throw new ApprovalRuleViolation(Violation.CODE_LOCKED,
					"Too many wrong one-time codes in a row: code entry is closed for a while");
		}
		if (verdict == CodeVerdict.USED) {
			throw new ApprovalRuleViolation(Violation.CODE_USED,
					"The one-time code was used already: the next one is needed");
		}
		if (verdict != CodeVerdict.ACCEPTED) {
			throw new ApprovalRuleViolation(Violation.CODE_REFUSED, "The one-time code was not accepted");
		}
	}

	/**
	 * Runs {@code action} for each of the requests, in a transaction of its own, and returns those it returned true for.
	 * A request that another transaction changed meanwhile, as another instance's run may, fails its own transaction
	 * alone: it is logged and left to the next run, and the others are kept. A listener that holds a lock until the
	 * transaction commits, as the audit trail does, holds it for one request at a time, and not for the whole run.
	 */
	private List<RequestId> eachOnItsOwn(List<RequestId> ids, Predicate<RequestId> action) {
		List<RequestId> done = new ArrayList<>();
		for (RequestId id : ids) {
			try {
				if (Boolean.TRUE.equals(transactions.execute(status -> action.test(id)))) {
					done.add(id);
				}
			}
			catch (OptimisticLockingFailureException e) {
				log.info("The approval request {} was changed by another transaction meanwhile, and is left to the next "
						+ "run", id);
			}
		}
		return done;
	}

	/** Expires the request when its deadline has passed, and publishes it. Returns whether it expired. */
	private boolean expire(RequestId id, Instant now) {
		ApprovalRequest request = load(id);
		if (!request.expireIfDue(now)) {
			return false;
		}
		save(request);
		return true;
	}

	/**
	 * Marks the reminder of the request that is due, and publishes it. Returns whether it published one. The mark is
	 * written on its own, see {@link ApprovalRequestRepository#markReminder}: when another run made the reminder
	 * meanwhile, or the request changed since it was read here, as a decision changes it, nothing is published. A
	 * request that is still pending is then reminded by the next run, which reads who is awaited then.
	 */
	private boolean remind(RequestId id, Instant now) {
		ApprovalRequest request = load(id);
		if (!request.remindIfDue(now) || !requests.markReminder(request)) {
			return false;
		}
		return publish(request);
	}

	private void update(RequestId id, Consumer<ApprovalRequest> action) {
		ApprovalRequest request = load(id);
		action.accept(request);
		save(request);
	}

	private ApprovalRequest load(RequestId id) {
		return requests.findById(id.value()).orElseThrow(() -> new UnknownApprovalRequest(id));
	}

	private static List<RequestId> ids(List<ApprovalRequest> found) {
		return found.stream().map(ApprovalRequest::id).toList();
	}

	/** Saves the request and publishes what it recorded. Returns whether it published anything. */
	private boolean save(ApprovalRequest request) {
		requests.save(request);
		return publish(request);
	}

	/** Publishes what the request recorded, in the caller's transaction. Returns whether it published anything. */
	private boolean publish(ApprovalRequest request) {
		List<Object> events = request.pullEvents();
		events.forEach(publisher::publishEvent);
		return !events.isEmpty();
	}
}

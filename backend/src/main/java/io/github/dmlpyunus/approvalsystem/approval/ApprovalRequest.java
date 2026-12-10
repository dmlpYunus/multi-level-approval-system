package io.github.dmlpyunus.approvalsystem.approval;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalCancelled;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalExpired;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalGranted;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRejected;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalReminderDue;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalReminderDue.Reminder;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRequested;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.DecisionRecorded;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalRuleViolation.Violation;
import io.github.dmlpyunus.approvalsystem.approval.Decision.Verdict;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * One request waiting for approval, and the rules that decide its outcome.
 * See docs/business-rules.md sections 2 to 6.
 */
@Entity
@Table(name = "approval_request")
public class ApprovalRequest {

	/** The longest title a request may have. */
	public static final int MAX_TITLE_LENGTH = 120;

	/** What a person is told who approves or rejects their own request. */
	static final String OWN_DECISION = "Nobody may decide on their own request";

	/** What an admin is told who bypasses their own request. */
	static final String OWN_BYPASS = "An admin cannot bypass their own request";

	/** What an admin is told who rejects their own request alone. */
	static final String OWN_REJECTION = "An admin cannot reject their own request alone";

	enum RuleKind {
		AUTO, COUNT, MAJORITY, ALL
	}

	@Id
	private UUID id;

	@Embedded
	private SubjectRef subject;

	private String title;

	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "approval_detail", joinColumns = @JoinColumn(name = "request_id"))
	@OrderColumn(name = "position")
	private List<Detail> details = new ArrayList<>();

	private int level;

	private UUID requesterId;

	// Policy snapshot, taken at submission
	@Enumerated(EnumType.STRING)
	private RuleKind quorumRule;
	@SuppressWarnings("unused") // kept in the row beside the rule; the engine works from the resolved quorum
	private Integer quorumRuleCount;
	private long timeoutSeconds;
	private boolean otpRequired;
	private boolean smsEnabled;

	@Embedded
	@AttributeOverride(name = "eligible", column = @Column(name = "quorum_eligible"))
	@AttributeOverride(name = "required", column = @Column(name = "quorum_required"))
	@AttributeOverride(name = "automatic", column = @Column(name = "quorum_automatic"))
	@AttributeOverride(name = "reduced", column = @Column(name = "quorum_reduced"))
	private Quorum quorum;

	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "approval_eligible_approver", joinColumns = @JoinColumn(name = "request_id"))
	@Column(name = "approver_id")
	private Set<UUID> eligibleApprovers = new HashSet<>();

	@ElementCollection(fetch = FetchType.EAGER)
	@CollectionTable(name = "approval_decision", joinColumns = @JoinColumn(name = "request_id"))
	@MapKeyColumn(name = "approver_id")
	private Map<UUID, Decision> decisions = new HashMap<>();

	private Instant submittedAt;

	private Instant deadline;

	// When each reminder went out, or null: see remindIfDue. Saving the request never writes them, nor are they part of
	// its version: ApprovalRequestRepository.markReminder writes them on their own. So a reminder does not make a
	// decision that loaded the request before it fail, and that decision does not write the mark away.
	@Column(updatable = false)
	private Instant firstRemindedAt;

	@Column(updatable = false)
	private Instant secondRemindedAt;

	@Enumerated(EnumType.STRING)
	private ApprovalStatus status;

	@Version
	private Long version;

	@Transient
	private final List<Object> events = new ArrayList<>();

	protected ApprovalRequest() {
		// for JPA
	}

	private ApprovalRequest(SubjectRef subject, int level, UserId requester, String title, List<Detail> details,
			ApprovalPolicy policy, Set<UserId> eligibleApprovers, Instant submittedAt) {
		this.id = UUID.randomUUID();
		this.subject = subject;
		this.title = title;
		this.details = new ArrayList<>(details);
		this.level = level;
		this.requesterId = requester.value();
		this.quorumRule = kindOf(policy.quorum());
		this.quorumRuleCount = policy.quorum() instanceof QuorumRule.Count count ? count.approvals() : null;
		this.timeoutSeconds = policy.timeout().toSeconds();
		this.otpRequired = policy.otpRequired();
		this.smsEnabled = policy.smsEnabled();
		this.eligibleApprovers = eligibleApprovers.stream().map(UserId::value).collect(Collectors.toSet());
		this.quorum = Quorum.resolve(policy.quorum(), eligibleApprovers.size());
		this.submittedAt = submittedAt;
		this.deadline = submittedAt.plus(quorum.automatic() ? Duration.ZERO : policy.timeout());
		this.status = ApprovalStatus.PENDING_APPROVAL;
	}

	/**
	 * Opens a request. {@code candidateApprovers} are the approvers whose approval level is high enough;
	 * the requester is removed from them. The {@code title} is what approvers read first, at most
	 * {@value #MAX_TITLE_LENGTH} characters once stripped. The {@code details} are labelled lines under it,
	 * at most {@value Detail#MAX_DETAILS}, each label once, kept in the order given; there may be none.
	 */
	public static ApprovalRequest submit(SubjectRef subject, int level, UserId requester, String title,
			List<Detail> details, ApprovalPolicy policy, Collection<UserId> candidateApprovers, Instant now) {
		Objects.requireNonNull(subject, "subject");
		Objects.requireNonNull(requester, "requester");
		Objects.requireNonNull(details, "details");
		Objects.requireNonNull(policy, "policy");
		Objects.requireNonNull(now, "now");
		if (level < 0) {
			throw new IllegalArgumentException("level must not be negative");
		}
		String stripped = title == null ? "" : title.strip();
		if (stripped.isEmpty()) {
			throw new IllegalArgumentException("A request needs a title");
		}
		if (stripped.length() > MAX_TITLE_LENGTH) {
			throw new IllegalArgumentException("A title has at most " + MAX_TITLE_LENGTH + " characters");
		}
		if (details.size() > Detail.MAX_DETAILS) {
			throw new IllegalArgumentException("A request has at most " + Detail.MAX_DETAILS + " details");
		}
		if (details.stream().map(Detail::label).distinct().count() != details.size()) {
			throw new IllegalArgumentException("Two details must not have the same label");
		}
		Set<UserId> eligible = new LinkedHashSet<>(candidateApprovers);
		eligible.remove(requester);

		ApprovalRequest request = new ApprovalRequest(subject, level, requester, stripped, details, policy, eligible,
				now);
		request.events.add(new ApprovalRequested(request.id(), subject, level, requester, Set.copyOf(eligible),
				request.quorum, policy, request.deadline, now, request.title, request.details()));
		if (request.quorum.automatic()) {
			request.grant(null, null, now);
		}
		return request;
	}

	public void approve(UserId approver, Instant now) {
		approve(approver, null, now);
	}

	/** Approves, with an optional reason of at most {@value Decision#MAX_REASON_LENGTH} characters. */
	public void approve(UserId approver, String reason, Instant now) {
		decide(approver, Decision.of(Verdict.APPROVE, now, reason), now);
	}

	public void reject(UserId approver, Instant now) {
		reject(approver, null, now);
	}

	/** Rejects, with an optional reason of at most {@value Decision#MAX_REASON_LENGTH} characters. */
	public void reject(UserId approver, String reason, Instant now) {
		decide(approver, Decision.of(Verdict.REJECT, now, reason), now);
	}

	/** An admin approves alone, skipping the quorum. */
	public void bypass(UserId admin, String reason, Instant now) {
		requireBypassableBy(admin, reason, now);
		grant(admin, reason, now);
	}

	/**
	 * Fails as {@link #approve} or {@link #reject} would at {@code now}, before it records anything: the request is not
	 * pending, or its deadline has passed; {@code approver} made it, is not eligible, or has decided already. Changes
	 * nothing.
	 */
	void requireDecidableBy(UserId approver, Instant now) {
		requirePendingBeforeDeadline(now);
		if (approver.value().equals(requesterId)) {
			throw new ApprovalRuleViolation(Violation.OWN_REQUEST, OWN_DECISION);
		}
		if (!eligibleApprovers.contains(approver.value())) {
			throw new ApprovalRuleViolation(Violation.NOT_ELIGIBLE, "Not an eligible approver of this request");
		}
		if (decisions.containsKey(approver.value())) {
			throw new ApprovalRuleViolation(Violation.ALREADY_DECIDED, "Decisions are final");
		}
	}

	/**
	 * Fails as {@link #bypass} would at {@code now}, before it grants anything: the request is not pending, or its
	 * deadline has passed; no reason is given; or {@code admin} made it. Changes nothing.
	 */
	void requireBypassableBy(UserId admin, String reason, Instant now) {
		requirePendingBeforeDeadline(now);
		requireReason(reason);
		if (admin.value().equals(requesterId)) {
			throw new ApprovalRuleViolation(Violation.OWN_REQUEST, OWN_BYPASS);
		}
	}

	/** An admin rejects alone. */
	public void rejectAsAdmin(UserId admin, String reason, Instant now) {
		requirePendingBeforeDeadline(now);
		requireReason(reason);
		if (admin.value().equals(requesterId)) {
			throw new ApprovalRuleViolation(Violation.OWN_REQUEST, OWN_REJECTION);
		}
		status = ApprovalStatus.REJECTED;
		events.add(new ApprovalRejected(id(), subject, admin, reason, now));
	}

	public void cancel(UserId user, Instant now) {
		requirePendingBeforeDeadline(now);
		if (!user.value().equals(requesterId)) {
			throw new ApprovalRuleViolation(Violation.NOT_REQUESTER, "Only the requester can cancel a request");
		}
		status = ApprovalStatus.CANCELLED;
		events.add(new ApprovalCancelled(id(), subject, user, now));
	}

	/** Marks the request expired when its deadline has passed. Returns whether it expired. */
	public boolean expireIfDue(Instant now) {
		if (status != ApprovalStatus.PENDING_APPROVAL || now.isBefore(deadline)) {
			return false;
		}
		status = ApprovalStatus.EXPIRED;
		events.add(new ApprovalExpired(id(), subject, now));
		return true;
	}

	/**
	 * Reminds the approvers who have not decided when a reminder is due: at {@link #secondReminderAt()}, and before it
	 * at {@link #firstReminderAt()}. Each is made once, and only on a request that is pending and before its deadline.
	 * A check that comes late, after the second moment, makes the second reminder alone, and so marks the first as
	 * done: it would tell the approvers nothing the second does not. Returns whether it marked a reminder.
	 * <p>
	 * It records an {@link ApprovalReminderDue} only when somebody is awaiting: a request with no eligible approver has
	 * nobody to remind, and is marked all the same, so that it is not looked at again for that reminder.
	 */
	public boolean remindIfDue(Instant now) {
		if (status != ApprovalStatus.PENDING_APPROVAL || quorum.automatic() || !now.isBefore(deadline)) {
			return false;
		}
		Reminder reminder;
		if (secondRemindedAt == null && !now.isBefore(secondReminderAt())) {
			reminder = Reminder.SECOND;
			firstRemindedAt = firstRemindedAt == null ? now : firstRemindedAt;
			secondRemindedAt = now;
		}
		else if (firstRemindedAt == null && !now.isBefore(firstReminderAt())) {
			reminder = Reminder.FIRST;
			firstRemindedAt = now;
		}
		else {
			return false;
		}
		Set<UserId> awaiting = eligibleApprovers.stream()
			.filter(approver -> !decisions.containsKey(approver))
			.map(UserId::new)
			.collect(Collectors.toUnmodifiableSet());
		if (!awaiting.isEmpty()) {
			events.add(new ApprovalReminderDue(id(), subject, reminder, awaiting, smsEnabled, deadline, now));
		}
		return true;
	}

	/** Remind approvers who have not decided yet: at half of the timeout. */
	public Instant firstReminderAt() {
		return submittedAt.plus(timeout().dividedBy(2));
	}

	/** Remind them again, by SMS too: at 90% of the timeout. */
	public Instant secondReminderAt() {
		return submittedAt.plus(timeout().multipliedBy(9).dividedBy(10));
	}

	/** When the first reminder went out, or null. */
	Instant firstRemindedAt() {
		return firstRemindedAt;
	}

	/** When the second reminder went out, or null. */
	Instant secondRemindedAt() {
		return secondRemindedAt;
	}

	/** The version the request was read at: every change that is saved raises it, and a reminder's mark does not. */
	long version() {
		return version;
	}

	public RequestId id() {
		return new RequestId(id);
	}

	public SubjectRef subject() {
		return subject;
	}

	public String title() {
		return title;
	}

	/** The labelled details, in the order the sender gave them. */
	public List<Detail> details() {
		return List.copyOf(details);
	}

	public int level() {
		return level;
	}

	public ApprovalStatus status() {
		return status;
	}

	public Quorum quorum() {
		return quorum;
	}

	public Instant deadline() {
		return deadline;
	}

	public UUID requesterId() {
		return requesterId;
	}

	public Instant submittedAt() {
		return submittedAt;
	}

	public List<UUID> eligibleApproverIds() {
		return eligibleApprovers.stream().sorted().toList();
	}

	/** The decision {@code approver} made, or null. */
	Decision decisionOf(UserId approver) {
		return decisions.get(approver.value());
	}

	public boolean hasDecided(UserId approver) {
		return decisions.containsKey(approver.value());
	}

	/** Every decision so far, the earliest first. Who may see them is the caller's concern. */
	public List<VoteView> votes() {
		return decisions.entrySet().stream()
			.map(e -> new VoteView(e.getKey(), e.getValue().verdict(), e.getValue().decidedAt(), e.getValue().reason()))
			.sorted(Comparator.comparing(VoteView::decidedAt))
			.toList();
	}

	public long approvals() {
		return count(Verdict.APPROVE);
	}

	public long rejections() {
		return count(Verdict.REJECT);
	}

	public boolean otpRequired() {
		return otpRequired;
	}

	/** Whether {@code approver} is eligible and has not decided yet. */
	public boolean awaitsDecisionFrom(UserId approver) {
		return eligibleApprovers.contains(approver.value()) && !decisions.containsKey(approver.value());
	}

	/** Returns the events recorded since the last call, and clears them. */
	public List<Object> pullEvents() {
		List<Object> pulled = List.copyOf(events);
		events.clear();
		return pulled;
	}

	private Duration timeout() {
		return Duration.ofSeconds(timeoutSeconds);
	}

	private void decide(UserId approver, Decision decision, Instant now) {
		requireDecidableBy(approver, now);
		decisions.put(approver.value(), decision);
		events.add(new DecisionRecorded(id(), subject, approver, decision.verdict(), decision.reason(), now));

		if (count(Verdict.APPROVE) >= quorum.required()) {
			grant(null, null, now);
		}
		else if (count(Verdict.REJECT) > quorum.eligible() - quorum.required()) {
			status = ApprovalStatus.REJECTED;
			events.add(new ApprovalRejected(id(), subject, null, null, now));
		}
	}

	private void grant(UserId bypassedBy, String reason, Instant now) {
		status = ApprovalStatus.APPROVED;
		events.add(new ApprovalGranted(id(), subject, bypassedBy, reason, now));
	}

	private long count(Verdict verdict) {
		return decisions.values().stream().filter(d -> d.verdict() == verdict).count();
	}

	private void requirePending() {
		if (status != ApprovalStatus.PENDING_APPROVAL) {
			throw new ApprovalRuleViolation(Violation.NOT_PENDING, "The request is " + status);
		}
	}

	private void requirePendingBeforeDeadline(Instant now) {
		requirePending();
		if (!now.isBefore(deadline)) {
			throw new ApprovalRuleViolation(Violation.DEADLINE_PASSED, "The deadline has passed");
		}
	}

	private static void requireReason(String reason) {
		if (reason == null || reason.isBlank()) {
			throw new ApprovalRuleViolation(Violation.REASON_REQUIRED, "A reason is required");
		}
	}

	private static RuleKind kindOf(QuorumRule rule) {
		return switch (rule) {
			case QuorumRule.Auto _ -> RuleKind.AUTO;
			case QuorumRule.Count _ -> RuleKind.COUNT;
			case QuorumRule.Majority _ -> RuleKind.MAJORITY;
			case QuorumRule.All _ -> RuleKind.ALL;
		};
	}
}

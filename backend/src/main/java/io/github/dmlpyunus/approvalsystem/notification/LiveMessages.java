package io.github.dmlpyunus.approvalsystem.notification;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalCancelled;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalExpired;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalGranted;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRejected;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRequested;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.DecisionRecorded;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange;
import io.github.dmlpyunus.approvalsystem.audit.AuditAction;
import io.github.dmlpyunus.approvalsystem.audit.AuditEvents.EntryAppended;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents.OrderPlaced;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents.OrderStatusChanged;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Set;
import java.util.UUID;

/**
 * Turns the modules' events into live messages for the people they concern: a request's eligible approvers
 * and every admin hear about the request, whoever sent it hears when it opens and when it closes, a trader hears
 * about their own orders, admins about the audit trail. Admins also hear of what they are told of by e-mail or SMS: a
 * bypass by another admin, a quorum that was reduced, a request that nobody may approve. The {@code inbox} message,
 * which tells a person that a message was written for them, is sent by {@link MessagePlanner}, after it has committed
 * the message.
 */
@Component
class LiveMessages {

	/** The {@code request} message. */
	record RequestChanged(UUID requestId, Change change) {
	}

	/** The {@code mine} message, for whoever sent a request. It names nothing: the app loads their requests again. */
	record MineChanged() {
	}

	/** The {@code order} message. */
	record OrderChanged(UUID orderId) {
	}

	/** The {@code audit} message, for admins. */
	record AuditChanged(long seq) {
	}

	/** The {@code inbox} message: a message was written for the person, for their test box. It names nothing of it. */
	record InboxChanged() {
	}

	/**
	 * The {@code alert} message, for admins. The field is {@code alert} and not {@code kind}: the web app's live message
	 * is named by its {@code kind}, which is the event's name.
	 */
	record AlertRaised(UUID requestId, Alert alert) {
	}

	enum Alert {
		BYPASS, QUORUM_REDUCED, NO_APPROVER
	}

	enum Change {
		SUBMITTED, DECIDED, CLOSED
	}

	/** The changes after which the person's token is no longer accepted, see {@code identity.ActiveAccountTokens}. */
	private static final Set<AuditAction> ENDS_TOKENS = Set.of(AuditAction.USER_CLOSED, AuditAction.PASSWORD_RESET,
			AuditAction.CODE_RESET);

	private final LiveUpdates live;
	private final ApprovalService approvals;

	LiveMessages(LiveUpdates live, ApprovalService approvals) {
		this.live = live;
		this.approvals = approvals;
	}

	@ApplicationModuleListener
	void on(ApprovalRequested event) {
		// an automatic request is granted at once: there is nothing to decide
		if (!event.quorum().automatic()) {
			request(event.requestId(), event.eligibleApprovers(), Change.SUBMITTED);
		}
		// the admins are e-mailed of these two as well: an automatic request is neither
		if (event.quorum().reduced()) {
			live.toAdmins("alert", new AlertRaised(event.requestId().value(), Alert.QUORUM_REDUCED));
		}
		if (event.quorum().adminOnly()) {
			live.toAdmins("alert", new AlertRaised(event.requestId().value(), Alert.NO_APPROVER));
		}
		// its requester hears of an automatic one too, and then that it was granted
		mine(event.requester());
	}

	@ApplicationModuleListener
	void on(DecisionRecorded event) {
		request(event.requestId(), Change.DECIDED);
	}

	@ApplicationModuleListener
	void on(ApprovalGranted event) {
		// every admin but the one who bypassed: they know, and see the request close
		if (event.bypassedBy() != null) {
			live.toAdminsExcept(event.bypassedBy(), "alert", new AlertRaised(event.requestId().value(), Alert.BYPASS));
		}
		closed(event.requestId());
	}

	@ApplicationModuleListener
	void on(ApprovalRejected event) {
		closed(event.requestId());
	}

	@ApplicationModuleListener
	void on(ApprovalExpired event) {
		closed(event.requestId());
	}

	@ApplicationModuleListener
	void on(ApprovalCancelled event) {
		closed(event.requestId());
	}

	@ApplicationModuleListener
	void on(OrderPlaced event) {
		live.toUser(event.trader(), "order", new OrderChanged(event.orderId()));
	}

	@ApplicationModuleListener
	void on(OrderStatusChanged event) {
		live.toUser(event.trader(), "order", new OrderChanged(event.orderId()));
	}

	@ApplicationModuleListener
	void on(EntryAppended event) {
		live.toAdmins("audit", new AuditChanged(event.seq()));
	}

	/**
	 * An admin change that ends the person's tokens, a closing or a reset of the password or of the code, ends their
	 * open stream as well: the token it was opened with is no longer accepted. It runs after the change commits, so a
	 * change that rolls back cuts nothing.
	 */
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	void on(AdminChange change) {
		if (ENDS_TOKENS.contains(change.action()) && "user".equals(change.target().type())) {
			live.disconnect(new UserId(UUID.fromString(change.target().id())));
		}
	}

	/** A request ended. Its approvers hear it, and so does its requester, whom only the request names. */
	private void closed(RequestId id) {
		request(id, Change.CLOSED);
		mine(new UserId(approvals.view(id).requesterId()));
	}

	private void request(RequestId id, Change change) {
		request(id, approvals.eligibleApprovers(id), change);
	}

	private void request(RequestId id, Set<UserId> eligible, Change change) {
		live.toApproversAndAdmins(eligible, "request", new RequestChanged(id.value(), change));
	}

	private void mine(UserId requester) {
		live.toUser(requester, "mine", new MineChanged());
	}
}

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
import io.github.dmlpyunus.approvalsystem.audit.AccountEvent;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange;
import io.github.dmlpyunus.approvalsystem.audit.AuditEvents.EntryAppended;
import io.github.dmlpyunus.approvalsystem.identity.TokensEnded;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents.OrderPlaced;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents.OrderStatusChanged;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Set;
import java.util.UUID;

/**
 * Turns the modules' events into live messages for the people they concern: a request's eligible approvers
 * and every admin hear about the request, whoever sent it hears when it opens and when it closes, a trader hears
 * about their own orders, admins about the audit trail. Admins also hear of what they are told of by e-mail or
 * SMS about a request: a bypass by another admin, a quorum that was reduced, a request that nobody may approve. Every
 * admin is told when a user, a connected system or the rule of a level changed ({@code users}, {@code systems},
 * {@code policies}), so that their lists are read again, and every open stream when a system changed
 * ({@code types}), as the type names come from the systems. These are sent only once the change has committed. The
 * {@code inbox} message, which tells a person that a message was written for them, is sent by
 * {@link MessagePlanner}, after it has committed the message.
 * <p>
 * The listeners are {@code @Async @TransactionalEventListener}, not {@code @ApplicationModuleListener}: that would
 * hold a pooled database connection in a transaction of its own while a send to a slow browser blocks. A listener that
 * reads the database before it sends, such as {@link ApprovalService#eligibleApprovers}, does so in the short
 * transaction of that call, and the send is made outside any. A live message is a push the app can do without, as it
 * loads the lists again when it opens, so a send that fails is not made again.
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

	/** The {@code users} message, for admins. It names nothing: the app loads the users again. */
	record UsersChanged() {
	}

	/** The {@code systems} message, for admins. It names nothing: the app loads the systems again. */
	record SystemsChanged() {
	}

	/** The {@code policies} message, for admins. It names nothing: the app loads the rules again. */
	record PoliciesChanged() {
	}

	/** The {@code types} message, for everyone. It names nothing: the app loads the type names again. */
	record TypesChanged() {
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

	private final LiveUpdates live;
	private final ApprovalService approvals;

	LiveMessages(LiveUpdates live, ApprovalService approvals) {
		this.live = live;
		this.approvals = approvals;
	}

	@Async
	@TransactionalEventListener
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

	@Async
	@TransactionalEventListener
	void on(DecisionRecorded event) {
		request(event.requestId(), Change.DECIDED);
	}

	@Async
	@TransactionalEventListener
	void on(ApprovalGranted event) {
		// every admin but the one who bypassed: they know, and see the request close
		if (event.bypassedBy() != null) {
			live.toAdminsExcept(event.bypassedBy(), "alert", new AlertRaised(event.requestId().value(), Alert.BYPASS));
		}
		closed(event.requestId());
	}

	@Async
	@TransactionalEventListener
	void on(ApprovalRejected event) {
		closed(event.requestId());
	}

	@Async
	@TransactionalEventListener
	void on(ApprovalExpired event) {
		closed(event.requestId());
	}

	@Async
	@TransactionalEventListener
	void on(ApprovalCancelled event) {
		closed(event.requestId());
	}

	@Async
	@TransactionalEventListener
	void on(OrderPlaced event) {
		live.toUser(event.trader(), "order", new OrderChanged(event.orderId()));
	}

	@Async
	@TransactionalEventListener
	void on(OrderStatusChanged event) {
		live.toUser(event.trader(), "order", new OrderChanged(event.orderId()));
	}

	@Async
	@TransactionalEventListener
	void on(EntryAppended event) {
		live.toAdmins("audit", new AuditChanged(event.seq()));
	}

	/**
	 * A change that ends the person's tokens, a closing, a reset of the password or of the code, or their own choice of
	 * a password, ends their open streams as well: the token they were opened with is no longer accepted. It runs after
	 * the change commits, so a change that rolls back cuts nothing.
	 */
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	void on(TokensEnded event) {
		live.disconnect(new UserId(event.userId()));
	}

	/**
	 * An admin's change to a user, a system or the rule of a level. It runs after the change commits, and not in the
	 * admin's request: a stream that stopped reading must not hold up their save.
	 */
	@Async
	@TransactionalEventListener
	void on(AdminChange event) {
		switch (event.target().type()) {
			case "user" -> live.toAdmins("users", new UsersChanged());
			case "system" -> {
				live.toAdmins("systems", new SystemsChanged());
				live.toEveryone("types", new TypesChanged());
			}
			case "level" -> live.toAdmins("policies", new PoliciesChanged());
			default -> {
			}
		}
	}

	/** A person's account changed without an admin's hand, such as a phone linked: the admins' users list shows it. */
	@Async
	@TransactionalEventListener
	void on(AccountEvent event) {
		if (event.target().type().equals("user")) {
			live.toAdmins("users", new UsersChanged());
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

package io.github.dmlpyunus.approvalsystem.notification;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalGranted;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalReminderDue;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalReminderDue.Reminder;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRequested;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalView;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Target;
import io.github.dmlpyunus.approvalsystem.identity.Contact;
import io.github.dmlpyunus.approvalsystem.identity.Contacts;
import io.github.dmlpyunus.approvalsystem.identity.Role;
import io.github.dmlpyunus.approvalsystem.identity.UserLookup;
import io.github.dmlpyunus.approvalsystem.identity.UserSummary;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Turns the engine's events into one stored message for each person and channel they are to be told by: the approvers
 * of a new request, those who have not decided when time runs out, and the other admins when an admin bypasses or when
 * a request cannot be decided by the approvers it asked for. An admin's change that asks for their one-time code is
 * told to the other admins as well. Nothing is sent here. Who hears what is the table of the design, and a message is
 * kept only for a person whose account is open and for a channel that {@link Channels#keeps}.
 * <p>
 * An event may be handed over more than once, and the listeners run after the transaction that published it has
 * committed, each in a transaction of its own: a message is written once for its event, recipient and channel, and the
 * repeat is not an error. A message keeps the recipient's name and address as they are at that moment, and the
 * request's type, title and deadline, or the facts of the admin's change: its text is written when it is sent.
 * <p>
 * With the demo data, whoever got a message is told so live, as {@code inbox}, for the test boxes to show it. That is
 * done once the listener's transaction has committed, and not before: a box that is read when the push arrives must
 * already hold the message. A person is told once for an event, however many messages it wrote for them.
 */
@Component
class MessagePlanner {

	/** How long an alert to the admins is of use, counted from when it was planned. */
	static final Duration ALERT_LIFETIME = Duration.ofHours(24);

	private final MessageRepository messages;
	private final Contacts contacts;
	private final UserLookup users;
	private final Channels channels;
	private final ApprovalService approvals;
	private final Clock clock;
	private final LiveUpdates live;

	MessagePlanner(MessageRepository messages, Contacts contacts, UserLookup users, Channels channels,
			ApprovalService approvals, Clock clock, LiveUpdates live) {
		this.messages = messages;
		this.contacts = contacts;
		this.users = users;
		this.channels = channels;
		this.approvals = approvals;
		this.clock = clock;
		this.live = live;
	}

	/** What the messages about one request say of it: its type, its title and when it must be decided by. */
	private record Subject(RequestId request, String type, String title, Instant deadline) {

		/** A title that is null, as a request from before there were titles hands over again, is taken as empty. */
		Subject {
			title = Objects.requireNonNullElse(title, "");
		}
	}

	/** The message of one recipient by one channel, to their address there, on its way as {@code delivery} says. */
	@FunctionalInterface
	private interface Written {

		Message to(Contact recipient, Channel channel, String address, Delivery delivery);
	}

	/**
	 * An approver of a new request is told of it, and so are the admins when the quorum gave way or nobody is eligible.
	 */
	@ApplicationModuleListener
	void on(ApprovalRequested event) {
		// an automatic request is granted at once: there is nothing to decide, so nobody is asked
		if (event.quorum().automatic()) {
			return;
		}
		Instant now = clock.instant();
		Subject subject = new Subject(event.requestId(), event.subject().type(), event.title(), event.deadline());
		List<Channel> on = event.policy().smsEnabled() ? List.of(Channel.EMAIL, Channel.SMS) : List.of(Channel.EMAIL);
		Set<UUID> told = new HashSet<>();
		keep(approvers(event.eligibleApprovers()), MessageKind.NEW_REQUEST, subject, now, event.deadline(), on, told);
		if (event.quorum().reduced()) {
			keep(contacts.activeAdmins(), MessageKind.QUORUM_REDUCED, subject, now, now.plus(ALERT_LIFETIME),
					List.of(Channel.EMAIL), told);
		}
		if (event.quorum().adminOnly()) {
			keep(contacts.activeAdmins(), MessageKind.NO_APPROVER, subject, now, now.plus(ALERT_LIFETIME),
					List.of(Channel.EMAIL), told);
		}
		tellAfterCommit(told);
	}

	/** The approvers who have not decided are reminded, by SMS at the second reminder and at a level that asks for it. */
	@ApplicationModuleListener
	void on(ApprovalReminderDue event) {
		boolean first = event.reminder() == Reminder.FIRST;
		Instant now = clock.instant();
		// the event names the deadline and not the title
		Subject subject = new Subject(event.requestId(), event.subject().type(), approvals.view(event.requestId()).title(),
				event.deadline());
		List<Channel> on = !first || event.smsEnabled() ? List.of(Channel.EMAIL, Channel.SMS) : List.of(Channel.EMAIL);
		Set<UUID> told = new HashSet<>();
		keep(approvers(event.awaiting()), first ? MessageKind.FIRST_REMINDER : MessageKind.SECOND_REMINDER, subject, now,
				event.deadline(), on, told);
		tellAfterCommit(told);
	}

	/** Every admin but the one who bypassed is told of it, by e-mail and by SMS. */
	@ApplicationModuleListener
	void on(ApprovalGranted event) {
		if (event.bypassedBy() == null) {
			return;
		}
		Instant now = clock.instant();
		// the event names neither the title nor the deadline
		ApprovalView request = approvals.view(event.requestId());
		Subject subject = new Subject(event.requestId(), event.subject().type(), request.title(), request.deadline());
		List<Contact> others = contacts.activeAdmins().stream()
			.filter(admin -> !admin.id().equals(event.bypassedBy().value()))
			.toList();
		Set<UUID> told = new HashSet<>();
		keep(others, MessageKind.BYPASS, subject, now, now.plus(ALERT_LIFETIME), List.of(Channel.EMAIL, Channel.SMS), told);
		tellAfterCommit(told);
	}

	/**
	 * Every admin but the one who made it is told, by e-mail and by SMS, of a change that asked for their one-time code:
	 * an approver or an admin added or opened again, a password or a code reset, a level's rule changed, a system
	 * connected or given a new key. Adding a trader or a requester, or opening their account again, asks for no code,
	 * and nor does any other change: nobody is told of them here. A message names the admin, the change and what it was
	 * made to, and never a password, a key or a code, which the event does not hold.
	 */
	@ApplicationModuleListener
	void on(AdminChange event) {
		if (!askedForACode(event)) {
			return;
		}
		Instant now = clock.instant();
		Target target = event.target();
		// the admin's name as it is now, as the event holds their id alone; an id that names nobody is shown as it is
		String actor = users.find(event.actorId()).map(UserSummary::displayName).orElse(event.actorId().toString());
		// a level is told by its number, as the name it has is the database's, in English
		String targetName = target.type().equals("level") ? target.id() : target.name();
		String key = "admin-change/" + event.actorId() + "/" + event.action() + "/" + target.type() + "/" + target.id()
				+ "/" + event.occurredAt();
		List<Contact> others = contacts.activeAdmins().stream()
			.filter(admin -> !admin.id().equals(event.actorId()))
			.toList();
		Set<UUID> told = new HashSet<>();
		keep(others, List.of(Channel.EMAIL, Channel.SMS), told,
				(recipient, channel, address, delivery) -> Message.adminChange(key, channel, recipient.id(),
						recipient.displayName(), address, actor, event.action(), target.type(), targetName, now, delivery,
						now.plus(ALERT_LIFETIME)));
		tellAfterCommit(told);
	}

	/**
	 * Whether the change asked for the admin's one-time code. Adding a user and opening one again ask for it for an
	 * approver or an admin, whose role is read as it is now: a role never changes.
	 */
	private boolean askedForACode(AdminChange event) {
		return switch (event.action()) {
			case PASSWORD_RESET, CODE_RESET, RULE_CHANGED, SYSTEM_ADDED, SYSTEM_KEY_RENEWED -> true;
			case USER_ADDED, USER_REOPENED -> users.find(UUID.fromString(event.target().id()))
				.map(UserSummary::role)
				.filter(role -> role == Role.APPROVER || role == Role.ADMIN)
				.isPresent();
			default -> false;
		};
	}

	/** The open accounts among {@code people}: a person who is closed, or unknown, is not told. */
	private List<Contact> approvers(Set<UserId> people) {
		return people.stream().map(person -> contacts.active(person.value())).flatMap(Optional::stream).toList();
	}

	/** Writes the messages of {@code kind} about the request, as {@link #keep(Collection, List, Set, Written)} does. */
	private void keep(Collection<Contact> recipients, MessageKind kind, Subject subject, Instant createdAt,
			Instant giveUpAt, List<Channel> on, Set<UUID> told) {
		keep(recipients, on, told, (recipient, channel, address, delivery) -> new Message(
				subject.request().value() + "/" + kind, kind, channel, recipient.id(), recipient.displayName(), address,
				subject.request().value(), subject.type(), subject.title(), subject.deadline(), createdAt, delivery,
				giveUpAt));
	}

	/**
	 * Writes the message of each recipient for each of the channels that are kept, and adds to {@code told} each
	 * recipient for whom a message was written, as against one that was there already.
	 */
	private void keep(Collection<Contact> recipients, List<Channel> on, Set<UUID> told, Written written) {
		for (Channel channel : on) {
			if (!channels.keeps(channel)) {
				continue;
			}
			Delivery delivery = channels.sends(channel) ? Delivery.WAITING : Delivery.NO_SENDER;
			for (Contact recipient : recipients) {
				String address = channel == Channel.EMAIL ? recipient.email() : recipient.phoneNumber();
				if (messages.addIfNew(written.to(recipient, channel, address, delivery))) {
					told.add(recipient.id());
				}
			}
		}
	}

	/**
	 * Tells each of {@code people}, live, that they have a message, once this transaction has committed. Only the test
	 * boxes show a message, so nobody is told without them; and a transaction that rolls back tells nobody.
	 */
	private void tellAfterCommit(Set<UUID> people) {
		if (people.isEmpty() || !channels.testBoxes()) {
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {

			@Override
			public void afterCommit() {
				people.forEach(person -> live.toUser(new UserId(person), "inbox", new LiveMessages.InboxChanged()));
			}
		});
	}
}

package io.github.dmlpyunus.approvalsystem.notification;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalStatus;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalView;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.UnknownApprovalRequest;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.Contacts;
import io.github.dmlpyunus.approvalsystem.notification.MessageTexts.Rendered;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Sends the messages that wait, through the sender of their channel, and records how it went. E-mail and SMS have a
 * delivery each, which runs again {@code app.notifications.delivery.interval} after its last run.
 * <p>
 * A run takes up to ten messages of its channel that are due, the oldest first, in a short transaction that adds an
 * attempt to each and leaves it to this run for ten minutes, see {@link MessageRepository#claim}: other runs, on this
 * instance or another, pass over them. It then writes each one in the installation's language and time zone and sends
 * it, outside any transaction. A message that is sent is never sent again. One that fails is tried again after 30
 * seconds, then after a minute, two, four and so on up to ten minutes, until the next try would come after it is of
 * use: it has failed then. A message that comes to a try only once the time it is of use for has run out, as after the
 * application was down, is dropped instead of sent, at its first try too: a new request or a reminder once the
 * request's deadline has passed, whether or not the request has been expired yet. So is a message whose recipient's
 * account was closed meanwhile, and a new request or a reminder whose request was decided meanwhile, or that its
 * recipient has decided on. An alert to the admins is sent whatever became of its request; the alert of an admin's
 * change is about no request.
 * <p>
 * The scheduler runs every fixed-delay job of the application on one thread, the engine's expiry and reminders and the
 * resubmission of events included, and a run that waited on a provider there would hold them all up. A run therefore
 * hands the work of its channel to a virtual thread of the channel's own, and the next run leaves the channel alone
 * while that work is under way: a provider that hangs holds up its own channel, and nothing else.
 * <p>
 * A try whose outcome was lost, as when the application stops in the middle of a send, is made again when the lease
 * ends, and that message may reach its recipient twice. A failure is logged as a warning that names the message, the
 * channel, the attempt and the class of what went wrong, and never the address or the text.
 */
@Component
@EnableScheduling
@ConditionalOnBooleanProperty(name = "app.notifications.delivery.enabled", matchIfMissing = true)
class MessageDelivery implements DisposableBean {

	/** The most messages of a channel that one run takes. */
	static final int BATCH = 10;

	/** How long a message that is taken for a try is left to that try, before another run may take it as lost. */
	static final Duration LEASE = Duration.ofMinutes(10);

	/** The wait after the first failed try, which doubles with each one after it. */
	static final Duration FIRST_WAIT = Duration.ofSeconds(30);

	/** The longest wait between two tries. */
	static final Duration LONGEST_WAIT = Duration.ofMinutes(10);

	/** How long the application, when it stops, waits for a run that is under way to finish. */
	static final Duration STOP_WAIT = Duration.ofSeconds(10);

	private static final Logger log = LoggerFactory.getLogger(MessageDelivery.class);

	private final MessageRepository messages;
	private final MessageTexts texts;
	private final NotificationSettings settings;
	private final ApprovalService approvals;
	private final Contacts contacts;
	private final Clock clock;
	private final EmailSender email;
	private final SmsSender sms;
	private final Map<Channel, SimpleAsyncTaskExecutor> lanes = new EnumMap<>(Channel.class);

	/**
	 * @param email the e-mail sender, there while the installation has a mail host
	 * @param sms the SMS sender: a bean of one's own marked {@code @Primary}, or else the webhook, or none
	 */
	MessageDelivery(MessageRepository messages, MessageTexts texts, NotificationSettings settings,
			ApprovalService approvals, Contacts contacts, Clock clock, ObjectProvider<EmailSender> email,
			ObjectProvider<SmsSender> sms) {
		this.messages = messages;
		this.texts = texts;
		this.settings = settings;
		this.approvals = approvals;
		this.contacts = contacts;
		this.clock = clock;
		this.email = email.getIfAvailable();
		this.sms = sms.getIfAvailable();
		for (Channel channel : Channel.values()) {
			lanes.put(channel, lane(channel));
		}
	}

	@Scheduled(fixedDelayString = "${app.notifications.delivery.interval:5s}")
	void deliverEmails() {
		if (email != null) {
			handOff(Channel.EMAIL);
		}
	}

	@Scheduled(fixedDelayString = "${app.notifications.delivery.interval:5s}")
	void deliverTexts() {
		if (sms != null) {
			handOff(Channel.SMS);
		}
	}

	/** Waits a while for the runs that are under way, so that they record what they sent before the database closes. */
	@Override
	public void destroy() {
		lanes.values().forEach(SimpleAsyncTaskExecutor::close);
	}

	/** Starts a run of the channel on its own thread, unless the last one is still under way. */
	private void handOff(Channel channel) {
		try {
			lanes.get(channel).execute(() -> deliver(channel));
		}
		catch (TaskRejectedException e) {
			// the last run waits on its sender, or the application is stopping: this one is left out
		}
	}

	/** One run of a channel: takes the messages that are due, and tries each one. */
	private void deliver(Channel channel) {
		try {
			Instant now = clock.instant();
			for (Message message : messages.claim(channel, now, now.plus(LEASE), BATCH)) {
				try {
					deliver(message);
				}
				catch (RuntimeException e) {
					// not the sender's failure: the message stays taken until its lease ends, and is tried again then
					log.error("The {} message {} could not be delivered at attempt {}", channel, message.id(),
							message.attempts(), e);
				}
			}
		}
		catch (RuntimeException e) {
			// what the scheduler would log, on a thread that is not the scheduler's
			log.error("The delivery of {} messages failed", channel, e);
		}
	}

	/** Sends the message, unless it is of no use any more, and records the outcome. */
	private void deliver(Message message) {
		if (ofNoUse(message)) {
			messages.dropped(message.id(), message.attempts());
			return;
		}
		Rendered rendered = texts.render(message, settings.locale(), settings.zone());
		try {
			switch (message.channel()) {
				case EMAIL -> email.send(message.recipientName(), message.address(), rendered.subject(), rendered.text());
				case SMS -> sms.send(message.address(), rendered.text());
			}
		}
		catch (RuntimeException e) {
			failed(message, e);
			return;
		}
		messages.sent(message.id(), clock.instant());
	}

	/**
	 * Whether the message is of no use any more: the time it is of use for has run out, the request's deadline for a new
	 * request or a reminder, though the request may not be expired yet; its recipient's account was closed, as a closed
	 * user is never told anything; or it asks them for a decision that is not wanted from them now, a new request or a
	 * reminder of a request that no longer waits, or that waits no more for them as they have decided on it. An alert to
	 * the admins is news whatever became of the request, and the alert of an admin's change is about none.
	 */
	private boolean ofNoUse(Message message) {
		if (!clock.instant().isBefore(message.giveUpAt())) {
			return true;
		}
		if (contacts.active(message.recipientId()).isEmpty()) {
			return true;
		}
		return switch (message.kind()) {
			case NEW_REQUEST, FIRST_REMINDER, SECOND_REMINDER -> !awaits(message.requestId(), message.recipientId());
			case BYPASS, QUORUM_REDUCED, NO_APPROVER, ADMIN_ACTION -> false;
		};
	}

	/** Whether the request waits for a decision, and for the recipient's among them, as they have not decided on it. */
	private boolean awaits(UUID request, UUID recipient) {
		try {
			ApprovalView view = approvals.view(new RequestId(request), new UserId(recipient), false);
			return view.status() == ApprovalStatus.PENDING_APPROVAL && !view.decidedByMe();
		}
		catch (UnknownApprovalRequest e) {
			// a request that is not there waits for no decision
			return false;
		}
	}

	/**
	 * Records a failed try: the message is tried again after a wait that grows with each try, or not at all when that
	 * would be after it is of use. The log line names the message, the channel and the try, and the class of what went
	 * wrong: never the address or the text, which the message of an exception may hold.
	 */
	private void failed(Message message, RuntimeException failure) {
		String error = describe(failure);
		Instant next = clock.instant().plus(waitAfter(message.attempts()));
		if (next.isAfter(message.giveUpAt())) {
			messages.givenUp(message.id(), message.attempts(), error);
			log.warn("The {} message {} was not sent at attempt {} ({}), and is given up: it is of no use by the next",
					message.channel(), message.id(), message.attempts(), failure.getClass().getName());
		}
		else {
			messages.failed(message.id(), message.attempts(), error, next);
			log.warn("The {} message {} was not sent at attempt {} ({}), and is tried again at {}", message.channel(),
					message.id(), message.attempts(), failure.getClass().getName(), next);
		}
	}

	/** How long a message waits after {@code attempts} failed tries: 30 seconds, doubled with each, at most 10 minutes. */
	static Duration waitAfter(int attempts) {
		Duration wait = FIRST_WAIT.multipliedBy(1L << Math.clamp(attempts - 1, 0, 10));
		return wait.compareTo(LONGEST_WAIT) > 0 ? LONGEST_WAIT : wait;
	}

	/**
	 * Where the runs of a channel go: one at a time, each on a virtual thread of its own. A run that comes while the last
	 * one is under way is refused, and so is one that comes after the application began to stop.
	 */
	private static SimpleAsyncTaskExecutor lane(Channel channel) {
		SimpleAsyncTaskExecutor lane = new SimpleAsyncTaskExecutor(
				"delivery-" + channel.name().toLowerCase(Locale.ROOT) + "-");
		lane.setVirtualThreads(true);
		lane.setConcurrencyLimit(1);
		lane.setRejectTasksWhenLimitReached(true);
		lane.setTaskTerminationTimeout(STOP_WAIT.toMillis());
		return lane;
	}

	/** What the table keeps of a failure: the exception's class and the first line of its message. */
	private static String describe(RuntimeException failure) {
		String message = failure.getMessage();
		if (message == null || message.isBlank()) {
			return failure.getClass().getName();
		}
		return failure.getClass().getName() + ": " + message.strip().lines().findFirst().orElse("");
	}
}

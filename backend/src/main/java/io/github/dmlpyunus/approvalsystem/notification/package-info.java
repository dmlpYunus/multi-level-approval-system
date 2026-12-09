/**
 * Keeps people informed about what concerns them: live updates in the web app, over server-sent events, and e-mail and
 * SMS messages.
 * <p>
 * A live message names what changed, a request or an order, or, for an admin's change, that the users, the systems or
 * the level rules changed, and for everyone, that the request type names may have changed, and nothing more. The web
 * app then loads it through the API, so the visibility rules of {@code docs/business-rules.md} apply unchanged.
 * A requester hears that one of their requests was submitted or has closed, and not when someone decides on it: the
 * message names no request, and the web app loads their list again.
 * Admins also hear, as an {@code alert}, of what they are told of by e-mail or SMS about a request: another admin's
 * bypass, a quorum that was reduced, a request that nobody may approve. The admin who bypassed does not hear of their
 * own bypass.
 * Open streams live in this instance's memory: several instances would need a shared channel to fan out.
 * <p>
 * Each person who must hear of a request gets one message for each channel they are told by, stored when the engine's
 * event is heard by {@link MessagePlanner}: the approvers of a new request, those who have not decided at half and at
 * 90% of the time (reminders), every other admin when an admin bypasses, and every admin when the quorum was reduced or
 * nobody may approve (alerts to the admins). Every other admin is also told, by e-mail and SMS, of an admin's change
 * that asks for the admin's one-time code: an approver or an admin added or opened again, a password or a code reset,
 * a level's rule changed, a system connected, given a new key or opened again; and of a new e-mail address or phone
 * number of an approver or an admin, which the person hears of at the one they had, and of the closing of one. A
 * message keeps the facts, the request's type, title
 * and deadline, or who made the change, which change and what it was made to, and the recipient's name and address as
 * they were then, and not the text. Only users with an open account are told, and only through a channel that has a
 * sender or, with the demo data, a test box. A message waits for its sender, or, where the channel has none, is kept
 * for the test boxes.
 * <p>
 * {@link MessageTexts} writes the text from the facts, in Turkish or English, with a link that opens the request in
 * the web app, or the audit trail for an admin's change. The installation sets the web app's address, the language and
 * the time zone ({@code APP_URL}, {@code NOTIFICATION_LANGUAGE}, {@code NOTIFICATION_TIME_ZONE},
 * {@code NOTIFICATION_RETENTION}), and a value that is not valid stops the start.
 * <p>
 * {@link MessageDelivery} sends the messages that wait, e-mail and SMS each on its own, so that a provider that fails
 * or hangs holds up neither the other channel nor a decision. E-mail goes out over the SMTP server of
 * {@code MAIL_HOST} ({@link EmailConfiguration}), and SMS through {@link SmsSender}: the webhook of
 * {@code SMS_WEBHOOK_URL}, or a sender of one's own. A message that fails is tried again until it is of no use, a sent
 * one never; one that asks for a decision that has been made is dropped.
 * <p>
 * A job deletes a message {@code NOTIFICATION_RETENTION} (default 90 days) after it was written, once it is settled,
 * which is anything that no longer waits to be sent: a message that still waits is never deleted, however old.
 * <p>
 * With the demo data, where nobody has a real mailbox or a phone, each approver and admin reads their own messages in
 * a test mailbox and a test phone ({@link InboxController}, which exists only then): the newest 50 of each, written as
 * they would have been sent, in the language and the time zone of the screen, whatever became of their delivery, with
 * the ones that are unread counted. Both work whether or not a real sender is set up, and alongside it. A person is
 * told live, as {@code inbox}, that a message was written for them, once it is committed.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Notifications")
package io.github.dmlpyunus.approvalsystem.notification;

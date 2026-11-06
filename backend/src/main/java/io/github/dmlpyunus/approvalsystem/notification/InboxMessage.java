package io.github.dmlpyunus.approvalsystem.notification;

import java.time.Instant;
import java.util.UUID;

/**
 * A message in a test mailbox or phone, written as it would have been sent, in the language and zone of the screen.
 *
 * @param id the message's id: an e-mail is marked read by it
 * @param at when the message was written
 * @param read whether the person has read it
 * @param from who an e-mail is from, the installation's {@code MAIL_FROM}; null for an SMS, which has no sender
 * @param to who it is to: the name and address of the person for an e-mail, their phone number for an SMS
 * @param subject the subject of an e-mail; null for an SMS, which has none
 * @param text the text: the body of an e-mail, the one line of an SMS
 * @param link where the message opens in the web app, as a path
 */
record InboxMessage(UUID id, Instant at, boolean read, String from, String to, String subject, String text,
		String link) {
}

package io.github.dmlpyunus.approvalsystem.notification;

import io.github.dmlpyunus.approvalsystem.notification.MessageTexts.Rendered;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The test mailbox and phone of the demo: each approver and admin reads what would have been e-mailed and texted to
 * them, and only that. It exists only with the demo data, as the demo seeders do, where nobody has a real mailbox or a
 * phone to read their messages on.
 */
@Tag(name = "Test mailbox and phone",
		description = "The e-mails and SMS messages of the demo, for the people they are for")
@RestController
@ConditionalOnBooleanProperty(name = "app.demo.enabled", matchIfMissing = true)
@RequestMapping("/api/inbox")
class InboxController {

	/** The most messages a box answers with. */
	static final int LIMIT = 50;

	/** Who an e-mail is from when the installation sets no {@code MAIL_FROM}. */
	static final String DEFAULT_FROM = "Multi-Level Approval System <no-reply@example.com>";

	private static final Locale TURKISH = Locale.forLanguageTag("tr");

	private final MessageRepository messages;
	private final MessageTexts texts;
	private final Clock clock;
	private final String from;

	InboxController(MessageRepository messages, MessageTexts texts, Clock clock,
			@Value("${app.notifications.mail.from:}") String mailFrom) {
		this.messages = messages;
		this.texts = texts;
		this.clock = clock;
		this.from = mailFrom.isBlank() ? DEFAULT_FROM : mailFrom;
	}

	@Operation(summary = "My e-mails, or my SMS messages: the newest " + LIMIT + ", the newest first",
			description = "Only while the demo data is on, where nobody has a real mailbox or phone: the endpoint does "
					+ "not exist otherwise. Approvers and admins read their own messages and no one else's. Each one is "
					+ "written as it would have been sent, in the language (lang, en or tr, en by default) and with the "
					+ "deadline in the time zone (zone, a zone id such as Europe/Istanbul, UTC by default) that the "
					+ "screen asks for. A message is listed whatever became of its delivery. An e-mail comes from the "
					+ "installation's MAIL_FROM and goes to the person's name and address; an SMS has no sender and no "
					+ "subject and goes to their phone number. A zone or a language that is not valid is a 400, and a "
					+ "box that is neither email nor sms is not found.")
	@PreAuthorize("hasAnyRole('APPROVER', 'ADMIN')")
	@GetMapping("/{channel}")
	ResponseEntity<List<InboxMessage>> list(
			@Parameter(description = "The box: email or sms", schema = @Schema(allowableValues = { "email", "sms" }))
			@PathVariable String channel,
			@Parameter(description = "The language of the texts",
					schema = @Schema(allowableValues = { "en", "tr" }, defaultValue = "en"))
			@RequestParam(defaultValue = "en") String lang,
			@Parameter(description = "The time zone the deadline is shown in, such as Europe/Istanbul")
			@RequestParam(defaultValue = "UTC") String zone,
			@AuthenticationPrincipal Jwt caller) {
		Channel box = switch (channel) {
			case "email" -> Channel.EMAIL;
			case "sms" -> Channel.SMS;
			default -> null;
		};
		if (box == null) {
			return ResponseEntity.notFound().build();
		}
		Locale locale = localeOf(lang);
		ZoneId zoneId = zoneOf(zone);
		List<Message> found = messages.inbox(personOf(caller), box.name(), LIMIT);
		// the names of the connected systems' types are read once for the whole list, not once for each message
		List<Rendered> written = texts.render(found, locale, zoneId);
		List<InboxMessage> shown = new ArrayList<>(found.size());
		for (int i = 0; i < found.size(); i++) {
			shown.add(inboxMessage(found.get(i), written.get(i)));
		}
		return ResponseEntity.ok(shown);
	}

	@Operation(summary = "How many e-mails and SMS messages I have not read",
			description = "Only while the demo data is on. Counts the messages of mine that I have not read among the "
					+ "newest " + LIMIT + " of each box, the ones that the lists show: an older one is not counted, as no "
					+ "box shows it.")
	@PreAuthorize("hasAnyRole('APPROVER', 'ADMIN')")
	@GetMapping("/unread")
	Unread unread(@AuthenticationPrincipal Jwt caller) {
		UUID person = personOf(caller);
		return new Unread(messages.unread(person, Channel.EMAIL.name(), LIMIT),
				messages.unread(person, Channel.SMS.name(), LIMIT));
	}

	@Operation(summary = "Mark one of my e-mails as read",
			description = "Only while the demo data is on. Marking an e-mail that is read already changes nothing. "
					+ "An e-mail that is another person's, one that does not exist and the id of an SMS are all not "
					+ "found (404).")
	@PreAuthorize("hasAnyRole('APPROVER', 'ADMIN')")
	@ApiResponse(responseCode = "204", description = "The e-mail is marked as read.")
	@PostMapping("/email/{id}/read")
	ResponseEntity<Void> readEmail(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller) {
		if (messages.markEmailRead(id, personOf(caller), clock.instant()) == 0) {
			return ResponseEntity.notFound().build();
		}
		return ResponseEntity.noContent().build();
	}

	@Operation(summary = "Mark all of my SMS messages as read",
			description = "Only while the demo data is on. The phone shows them all at once, so opening it reads them "
					+ "all.")
	@PreAuthorize("hasAnyRole('APPROVER', 'ADMIN')")
	@PostMapping("/sms/read")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void readTexts(@AuthenticationPrincipal Jwt caller) {
		messages.markTextsRead(personOf(caller), clock.instant());
	}

	/** The message as the box shows it: an e-mail is from the installation's sender, an SMS from nobody. */
	private InboxMessage inboxMessage(Message message, Rendered written) {
		boolean email = message.channel() == Channel.EMAIL;
		return new InboxMessage(message.id(), message.createdAt(), message.readAt() != null, email ? from : null,
				email ? message.recipientName() + " <" + message.address() + ">" : message.address(), written.subject(),
				written.text(), written.link());
	}

	/** @throws IllegalArgumentException for a language the texts are not written in */
	private static Locale localeOf(String lang) {
		return switch (lang) {
			case "en" -> Locale.ENGLISH;
			case "tr" -> TURKISH;
			default -> throw new IllegalArgumentException("lang must be en or tr");
		};
	}

	/** @throws IllegalArgumentException for a zone that is not an id of one */
	private static ZoneId zoneOf(String zone) {
		try {
			return ZoneId.of(zone);
		}
		catch (DateTimeException e) {
			throw new IllegalArgumentException("zone must be a time zone, such as UTC or Europe/Istanbul");
		}
	}

	private static UUID personOf(Jwt caller) {
		return UUID.fromString(caller.getSubject());
	}
}

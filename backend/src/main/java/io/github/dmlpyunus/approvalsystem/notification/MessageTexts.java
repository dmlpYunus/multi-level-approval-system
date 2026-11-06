package io.github.dmlpyunus.approvalsystem.notification;

import io.github.dmlpyunus.approvalsystem.integration.ConnectedSystems;
import io.github.dmlpyunus.approvalsystem.integration.RequestTypeView;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Writes the text of a message from the facts kept with it, in Turkish or English: an e-mail has a subject and a body,
 * an SMS one line. A message holds the type, the title and the deadline of the request, and a link that opens it in the
 * web app, and nothing else of it. The text is written when it is sent, in the installation's language, and when a test
 * box shows it, in the screen's.
 * <p>
 * An order is an {@code Emir} or an {@code Order}. The request of a connected system is called what the system calls it,
 * as it has it: the name is never translated, nor is a title. A type that no system has any more shows its code. Every
 * language but Turkish is read as English.
 */
@Component
class MessageTexts {

	/** The longest title an SMS holds, the {@code …} that marks a cut one included. */
	static final int SMS_TITLE_LENGTH = 80;

	/** A line break with the blanks around it: a title that holds one reads as one line. */
	private static final Pattern LINE_BREAK = Pattern.compile("\\s*\\R\\s*");

	private static final Language TURKISH = new Language(
			DateTimeFormatter.ofPattern("d MMMM uuuu HH:mm", Locale.forLanguageTag("tr")), "Emir", "Sayın ", "Tür:",
			"Talep:", "Son tarih:", "son tarih", "Talebi açın:", "Bu iletiyi yanıtlamayın.", MessageTexts::turkish);

	private static final Language ENGLISH = new Language(DateTimeFormatter.ofPattern("d MMMM uuuu, HH:mm", Locale.ENGLISH),
			"Order", "Dear ", "Type:", "Request:", "Deadline:", "deadline", "Open the request:",
			"Do not reply to this message.", MessageTexts::english);

	/**
	 * A message as it is written: the subject, which an SMS does not have, the text, and the link as a path within the
	 * web app. The text holds the whole address.
	 */
	record Rendered(String subject, String text, String link) {
	}

	/** What a kind says: how its subject begins, the title following, and its opening line. */
	private record Wording(String subjectLead, String opening) {
	}

	/** What a language has: how a deadline is written, and the words around what the message holds. */
	private record Language(DateTimeFormatter deadlineFormat, String order, String greeting, String typeLabel,
			String requestLabel, String deadlineLabel, String smsDeadline, String openLabel, String noReply,
			Function<MessageKind, Wording> wording) {
	}

	private final ConnectedSystems systems;
	private final NotificationSettings settings;

	MessageTexts(ConnectedSystems systems, NotificationSettings settings) {
		this.systems = systems;
		this.settings = settings;
	}

	/**
	 * Writes {@code message} in the language of {@code locale}, with its deadline in {@code zone}.
	 */
	Rendered render(Message message, Locale locale, ZoneId zone) {
		Language language = locale.getLanguage().equals("tr") ? TURKISH : ENGLISH;
		Wording wording = language.wording().apply(message.kind());
		String type = typeName(message.requestType(), language);
		String deadline = deadline(message.deadline(), language, zone);
		String path = path(message);
		String url = settings.appUrl() + path;
		String title = oneLine(message.requestTitle());
		if (message.channel() == Channel.SMS) {
			String subject = wording.subjectLead() + shortened(title);
			return new Rendered(null, subject + ". " + type + ", " + language.smsDeadline() + " " + deadline + ". " + url,
					path);
		}
		// the body keeps the title as it was typed: only a subject is one line
		String text = String.join("\n", language.greeting() + message.recipientName() + ",", "", wording.opening(), "",
				language.typeLabel() + " " + type, language.requestLabel() + " " + message.requestTitle(),
				language.deadlineLabel() + " " + deadline, "", language.openLabel() + " " + url, "", language.noReply());
		return new Rendered(wording.subjectLead() + title, text, path);
	}

	/** Where a message opens in the web app, by who reads it and what they do there. */
	static String path(Message message) {
		return switch (message.kind()) {
			case NEW_REQUEST, FIRST_REMINDER, SECOND_REMINDER -> "/approvals/" + message.requestId();
			case QUORUM_REDUCED, NO_APPROVER -> "/admin";
			case BYPASS -> "/admin/audit";
		};
	}

	private static Wording turkish(MessageKind kind) {
		return switch (kind) {
			case NEW_REQUEST -> new Wording("Onayınızı bekleyen talep: ", "Onayınızı bekleyen yeni bir talep var.");
			case FIRST_REMINDER -> new Wording("Hatırlatma: ", "Kararınızı bekleyen bir talep var.");
			case SECOND_REMINDER -> new Wording("Son tarih yaklaşıyor: ",
					"Kararınızı bekleyen talebin son tarihi yaklaşıyor.");
			case BYPASS -> new Wording("Bypass ile onaylandı: ", "Bir talep bypass ile onaylandı.");
			case QUORUM_REDUCED -> new Wording("Onay sayısı düşürüldü: ",
					"Talebin gereken onay sayısı, uygun onaycı sayısına göre düşürüldü.");
			case NO_APPROVER -> new Wording("Uygun onaycı yok: ",
					"Talebin uygun onaycısı yok; talebe bir yönetici karar verebilir.");
		};
	}

	private static Wording english(MessageKind kind) {
		return switch (kind) {
			case NEW_REQUEST -> new Wording("Awaiting your approval: ", "A new request awaits your approval.");
			case FIRST_REMINDER -> new Wording("Reminder: ", "A request awaits your decision.");
			case SECOND_REMINDER -> new Wording("Deadline approaching: ",
					"The deadline of a request that awaits your decision is near.");
			case BYPASS -> new Wording("Approved by bypass: ", "A request was approved by bypass.");
			case QUORUM_REDUCED -> new Wording("Approvals needed reduced: ",
					"The approvals the request needs were reduced to its eligible approvers.");
			case NO_APPROVER -> new Wording("No eligible approver: ",
					"The request has no eligible approver; an admin can decide it.");
		};
	}

	/** What a request of the type is called: an order, or what its system calls it, or the code when no system has it. */
	private String typeName(String type, Language language) {
		if (type.equals(OrderEvents.ORDER_SUBJECT_TYPE)) {
			return language.order();
		}
		return systems.requestTypes().stream()
			.filter(known -> known.type().equals(type))
			.map(RequestTypeView::name)
			.findFirst()
			.orElse(type);
	}

	/** The deadline as it reads in the zone, with the zone's offset on that day: {@code (UTC)}, {@code (UTC+03:00)}. */
	private static String deadline(Instant deadline, Language language, ZoneId zone) {
		ZoneOffset offset = zone.getRules().getOffset(deadline);
		String shown = offset.getTotalSeconds() == 0 ? "UTC" : "UTC" + offset.getId();
		return language.deadlineFormat().format(deadline.atZone(zone)) + " (" + shown + ")";
	}

	/** The title on one line, as a subject needs it: a line break, with the blanks around it, is one space. */
	private static String oneLine(String title) {
		return LINE_BREAK.matcher(title.strip()).replaceAll(" ");
	}

	/** The title cut to what an SMS holds, between characters: a longer one ends in {@code …}. */
	private static String shortened(String title) {
		if (title.codePointCount(0, title.length()) <= SMS_TITLE_LENGTH) {
			return title;
		}
		return title.substring(0, title.offsetByCodePoints(0, SMS_TITLE_LENGTH - 1)).stripTrailing() + "…";
	}
}

package io.github.dmlpyunus.approvalsystem.notification;

import io.github.dmlpyunus.approvalsystem.audit.AuditAction;
import io.github.dmlpyunus.approvalsystem.integration.ConnectedSystems;
import io.github.dmlpyunus.approvalsystem.integration.RequestTypeView;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents;
import io.github.dmlpyunus.approvalsystem.trading.OrderSide;
import io.github.dmlpyunus.approvalsystem.trading.OrderTitle;
import org.springframework.stereotype.Component;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Writes the text of a message from the facts kept with it, in Turkish or English: an e-mail has a subject and a body,
 * an SMS one line. A message holds the type, the title and the deadline of the request, and a link into the web app,
 * and nothing else of it: the link opens the request for an approver, and for an admin the page that deals with an
 * alert, and the e-mail names which. The text is written when it is sent, in the installation's language, and when a
 * test box shows it, in the screen's.
 * <p>
 * The alert of an admin's change is about no request. It holds what the change is called, as the audit trail calls it,
 * what it was made to, a user or a system by its name and a level by its number, the name of the admin who made it,
 * and a link to the audit trail, which keeps the change with its values before and after. A password, a key or a code
 * is not among the facts of a message, so no text can hold one, and nor is an address: the alert of a new e-mail
 * address or phone number says that one changed, and the trail says to what.
 * <p>
 * An order is an {@code Emir} or an {@code Order}, and its title reads as the screens read it, in the language of the
 * message: {@code ASELS Al ₺60.000,00}, {@code ASELS Buy ₺60,000.00}; the title stored with it, such as
 * {@code ASELS BUY 500 @ 120.00}, is only read for its facts. The request of a connected system is called what the
 * system calls it in the language of the message, or in the other one when the system gives no name in that one: its
 * title is never translated, nor is the name of a system. A type that no system has any more shows its code. Every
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
			"Talep:", "Son tarih:", "son tarih", "Bu iletiyi yanıtlamayın.", MessageTexts::turkish,
			new OrderWords(Locale.forLanguageTag("tr"), "Al", "Sat"),
			new AdminWords("İşlem:", "Yönetici:", "Kullanıcı", "Sistem", "Seviye", MessageTexts::turkishChange,
					"Bir yönetici, bir kullanıcının e-posta adresini ya da telefon numarasını değiştirdi.",
					"Bir yönetici, bir kullanıcının hesabını kapattı."));

	private static final Language ENGLISH = new Language(DateTimeFormatter.ofPattern("d MMMM uuuu, HH:mm", Locale.ENGLISH),
			"Order", "Dear ", "Type:", "Request:", "Deadline:", "deadline", "Do not reply to this message.",
			MessageTexts::english, new OrderWords(Locale.ENGLISH, "Buy", "Sell"),
			new AdminWords("Action:", "Admin:", "User", "System", "Level", MessageTexts::englishChange,
					"An admin changed a user's e-mail address or phone number.", "An admin closed a user's account."));

	/**
	 * A message as it is written: the subject, which an SMS does not have, the text, and the link as a path within the
	 * web app. The text holds the whole address.
	 */
	record Rendered(String subject, String text, String link) {
	}

	/**
	 * What a kind says: how its subject begins, the title following, its opening line, and the words before its link,
	 * which name what the link opens: the request, for an approver, and for an admin the page that deals with it. An
	 * admin's change has no lead: its subject is the change and what it was made to.
	 */
	private record Wording(String subjectLead, String opening, String openLabel) {
	}

	/** How an order is told: the language its amount is written in, and what its two sides are called. */
	private record OrderWords(Locale numbers, String buy, String sell) {
	}

	/**
	 * What a language has: how a deadline is written, the words around what the message holds, how the amount of an
	 * order is written and what its sides are called, and what it says of an admin's change.
	 */
	private record Language(DateTimeFormatter deadlineFormat, String order, String greeting, String typeLabel,
			String requestLabel, String deadlineLabel, String smsDeadline, String noReply,
			Function<MessageKind, Wording> wording, OrderWords orderWords, AdminWords admin) {

		/** An order as the screens tell it, by its symbol, its side and what it comes to: {@code ASELS Al ₺60.000,00}. */
		String order(OrderTitle title) {
			DecimalFormat amount = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(orderWords.numbers()));
			return title.symbol() + " " + (title.side() == OrderSide.BUY ? orderWords.buy() : orderWords.sell()) + " ₺"
					+ amount.format(title.amount());
		}
	}

	/**
	 * The words of an admin's change: the labels of the change's line and of the admin's, what a user, a system and a
	 * level are called, which also label the line of what the change was made to, and what each change is called. The
	 * alert of a change that takes the admin's code opens with its kind's words; the two that take none open with
	 * their own: {@code contactChanged} for a new e-mail address or phone number, {@code userClosed} for a closing.
	 */
	private record AdminWords(String changeLabel, String adminLabel, String user, String system, String level,
			Function<AuditAction, String> change, String contactChanged, String userClosed) {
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
		return render(message, locale, zone, new TypeNames());
	}

	/**
	 * Writes each of {@code messages}, in the order given, as {@link #render(Message, Locale, ZoneId)} writes one. The
	 * names of the types are looked up once for the whole list, and not at all when none of its messages needs them, so
	 * that a box of fifty does not ask for them fifty times.
	 */
	List<Rendered> render(List<Message> messages, Locale locale, ZoneId zone) {
		TypeNames names = new TypeNames();
		return messages.stream().map(message -> render(message, locale, zone, names)).toList();
	}

	private Rendered render(Message message, Locale locale, ZoneId zone, TypeNames names) {
		Language language = locale.getLanguage().equals("tr") ? TURKISH : ENGLISH;
		Wording wording = language.wording().apply(message.kind());
		String path = path(message);
		String url = settings.appUrl() + path;
		if (message.kind() == MessageKind.ADMIN_ACTION) {
			return adminChange(message, language, wording, path, url);
		}
		String type = names.of(message.requestType(), language, locale);
		String deadline = deadline(message.deadline(), language, zone);
		String title = titleOf(message, language);
		if (message.channel() == Channel.SMS) {
			String subject = wording.subjectLead() + shortened(title);
			return new Rendered(null, subject + ". " + type + ", " + language.smsDeadline() + " " + deadline + ". " + url,
					path);
		}
		// a connected system writes the title: on one line, it cannot start a line of the body, such as the link's
		String text = String.join("\n", language.greeting() + message.recipientName() + ",", "", wording.opening(), "",
				language.typeLabel() + " " + type, language.requestLabel() + " " + title,
				language.deadlineLabel() + " " + deadline, "", wording.openLabel() + " " + url, "", language.noReply());
		return new Rendered(wording.subjectLead() + title, text, path);
	}

	/**
	 * The title on one line: that of a connected system as it was sent, that of an order, when it reads, in the words and
	 * numbers of the language, and as it was stored when it does not.
	 */
	private static String titleOf(Message message, Language language) {
		String title = oneLine(message.requestTitle());
		if (message.requestType().equals(OrderEvents.ORDER_SUBJECT_TYPE)) {
			return OrderTitle.read(title).map(language::order).orElse(title);
		}
		return title;
	}

	/**
	 * Writes the alert of an admin's change: its subject, and the first part of its SMS, is the change and what it was
	 * made to, and its body has a line for the change, one for what it was made to and one for the admin.
	 */
	private static Rendered adminChange(Message message, Language language, Wording wording, String path, String url) {
		AdminWords words = language.admin();
		String change = words.change().apply(message.action());
		// an admin writes the names: on one line, neither can start a line of the body, such as the link's
		String name = oneLine(message.targetName());
		String admin = oneLine(message.actorName());
		String called = switch (message.targetType()) {
			case "user" -> words.user();
			case "system" -> words.system();
			case "level" -> words.level();
			default -> message.targetType();
		};
		// a level's number says nothing on its own
		String target = message.targetType().equals("level") ? called + " " + name : name;
		String subject = wording.subjectLead() + change + ": " + target;
		if (message.channel() == Channel.SMS) {
			return new Rendered(null, subject + ". " + words.adminLabel() + " " + admin + ". " + url, path);
		}
		String opening = switch (message.action()) {
			case USER_CHANGED -> words.contactChanged();
			case USER_CLOSED -> words.userClosed();
			default -> wording.opening();
		};
		String text = String.join("\n", language.greeting() + message.recipientName() + ",", "", opening, "",
				words.changeLabel() + " " + change, called + ": " + name, words.adminLabel() + " " + admin, "",
				wording.openLabel() + " " + url, "", language.noReply());
		return new Rendered(subject, text, path);
	}

	/** Where a message opens in the web app, by who reads it and what they do there. */
	static String path(Message message) {
		return switch (message.kind()) {
			case NEW_REQUEST, FIRST_REMINDER, SECOND_REMINDER -> "/approvals/" + message.requestId();
			case QUORUM_REDUCED, NO_APPROVER -> "/admin";
			case BYPASS, ADMIN_ACTION -> "/admin/audit";
		};
	}

	private static Wording turkish(MessageKind kind) {
		return switch (kind) {
			case NEW_REQUEST -> new Wording("Onayınızı bekleyen talep: ", "Onayınızı bekleyen yeni bir talep var.",
					"Talebi açın:");
			case FIRST_REMINDER -> new Wording("Hatırlatma: ", "Kararınızı bekleyen bir talep var.", "Talebi açın:");
			case SECOND_REMINDER -> new Wording("Son tarih yaklaşıyor: ",
					"Kararınızı bekleyen talebin son tarihi yaklaşıyor.", "Talebi açın:");
			case BYPASS -> new Wording("Bypass ile onaylandı: ", "Bir talep bypass ile onaylandı.",
					"Denetim kaydını açın:");
			case QUORUM_REDUCED -> new Wording("Onay sayısı düşürüldü: ",
					"Talebin gereken onay sayısı, yetkili onaycı sayısına göre düşürüldü.", "Bekleyen talepleri açın:");
			case NO_APPROVER -> new Wording("Yetkili onaycı yok: ", "Talebin yetkili onaycısı yok.",
					"Bekleyen talepleri açın:");
			case ADMIN_ACTION -> new Wording("", "Bir yönetici, tek kullanımlık kod isteyen bir işlem yaptı.",
					"Denetim kaydını açın:");
		};
	}

	private static Wording english(MessageKind kind) {
		return switch (kind) {
			case NEW_REQUEST -> new Wording("Awaiting your approval: ", "A new request awaits your approval.",
					"Open the request:");
			case FIRST_REMINDER -> new Wording("Reminder: ", "A request awaits your decision.", "Open the request:");
			case SECOND_REMINDER -> new Wording("Deadline approaching: ",
					"The deadline of a request that awaits your decision is near.", "Open the request:");
			case BYPASS -> new Wording("Approved by bypass: ", "A request was approved by bypass.",
					"Open the audit trail:");
			case QUORUM_REDUCED -> new Wording("Approvals needed reduced: ",
					"The approvals the request needs were reduced to its eligible approvers.",
					"Open the pending requests:");
			case NO_APPROVER -> new Wording("No eligible approver: ", "The request has no eligible approver.",
					"Open the pending requests:");
			case ADMIN_ACTION -> new Wording("", "An admin made a change that takes a one-time code.",
					"Open the audit trail:");
		};
	}

	/**
	 * What each change that tells the other admins is called, as the audit trail calls it. The others tell nobody, and
	 * are named as they are recorded.
	 */
	private static String turkishChange(AuditAction action) {
		return switch (action) {
			case USER_ADDED -> "Kullanıcı eklendi";
			case USER_CHANGED -> "Kullanıcı değiştirildi";
			case USER_CLOSED -> "Kullanıcı kapatıldı";
			case USER_REOPENED -> "Kullanıcı yeniden açıldı";
			case PASSWORD_RESET -> "Şifre sıfırlandı";
			case CODE_RESET -> "Kod sıfırlandı";
			case RULE_CHANGED -> "Kural değiştirildi";
			case SYSTEM_ADDED -> "Sistem bağlandı";
			case SYSTEM_KEY_RENEWED -> "Anahtar yenilendi";
			case SYSTEM_REOPENED -> "Sistem yeniden açıldı";
			default -> action.name();
		};
	}

	private static String englishChange(AuditAction action) {
		return switch (action) {
			case USER_ADDED -> "User added";
			case USER_CHANGED -> "User changed";
			case USER_CLOSED -> "User closed";
			case USER_REOPENED -> "User reopened";
			case PASSWORD_RESET -> "Password reset";
			case CODE_RESET -> "Code reset";
			case RULE_CHANGED -> "Rule changed";
			case SYSTEM_ADDED -> "System connected";
			case SYSTEM_KEY_RENEWED -> "Key renewed";
			case SYSTEM_REOPENED -> "System reopened";
			default -> action.name();
		};
	}

	/**
	 * What the requests of the types are called, for the messages of one call. The connected systems are read when the
	 * first message of a system's type needs them, and no more than once.
	 */
	private final class TypeNames {

		private List<RequestTypeView> known;

		/**
		 * What a request of the type is called: an order, or what its system calls it in the language of
		 * {@code locale}, or the code when no system has it.
		 */
		String of(String type, Language language, Locale locale) {
			if (type.equals(OrderEvents.ORDER_SUBJECT_TYPE)) {
				return language.order();
			}
			if (known == null) {
				known = systems.requestTypes();
			}
			return known.stream()
				.filter(each -> each.type().equals(type))
				.map(each -> each.nameIn(locale))
				.findFirst()
				.orElse(type);
		}
	}

	/** The deadline as it reads in the zone, with the zone's offset on that day: {@code (UTC)}, {@code (UTC+03:00)}. */
	private static String deadline(Instant deadline, Language language, ZoneId zone) {
		ZoneOffset offset = zone.getRules().getOffset(deadline);
		String shown = offset.getTotalSeconds() == 0 ? "UTC" : "UTC" + offset.getId();
		return language.deadlineFormat().format(deadline.atZone(zone)) + " (" + shown + ")";
	}

	/**
	 * The title on one line, as a subject, an SMS and a line of the body need it: a line break, with the blanks around
	 * it, is one space.
	 */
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

package io.github.dmlpyunus.approvalsystem.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.dmlpyunus.approvalsystem.audit.AuditAction;
import io.github.dmlpyunus.approvalsystem.integration.ConnectedSystems;
import io.github.dmlpyunus.approvalsystem.integration.RequestTypeView;
import io.github.dmlpyunus.approvalsystem.notification.MessageTexts.Rendered;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * The texts of the messages: the subject and the opening line of each kind in both languages, the body, the SMS, how
 * the type and the deadline read, and where the link goes; and what the alert of an admin's change says instead of a
 * request's type, title and deadline.
 */
class MessageTextsTest {

	static final Locale TURKISH = Locale.forLanguageTag("tr");
	static final Locale ENGLISH = Locale.ENGLISH;
	static final ZoneId UTC = ZoneId.of("UTC");
	static final UUID REQUEST = UUID.fromString("7c1d2f0e-3b5a-4c8d-9e1f-2a3b4c5d6e7f");
	static final Instant DEADLINE = Instant.parse("2026-11-06T14:11:00Z");
	static final String TITLE = "AKBNK 100 adet alış";
	static final String APP_URL = "https://approvals.example.com";

	/**
	 * What the design says each kind has, with {title} where the title goes, and the words before its link, which say
	 * what the link opens.
	 */
	record Wording(MessageKind kind, String subjectTr, String subjectEn, String openingTr, String openingEn,
			String linkTr, String linkEn) {
	}

	static final List<Wording> WORDINGS = List.of(
			new Wording(MessageKind.NEW_REQUEST, "Onayınızı bekleyen talep: {title}", "Awaiting your approval: {title}",
					"Onayınızı bekleyen yeni bir talep var.", "A new request awaits your approval.", "Talebi açın:",
					"Open the request:"),
			new Wording(MessageKind.FIRST_REMINDER, "Hatırlatma: {title}", "Reminder: {title}",
					"Kararınızı bekleyen bir talep var.", "A request awaits your decision.", "Talebi açın:",
					"Open the request:"),
			new Wording(MessageKind.SECOND_REMINDER, "Son tarih yaklaşıyor: {title}", "Deadline approaching: {title}",
					"Kararınızı bekleyen talebin son tarihi yaklaşıyor.",
					"The deadline of a request that awaits your decision is near.", "Talebi açın:", "Open the request:"),
			new Wording(MessageKind.BYPASS, "Bypass ile onaylandı: {title}", "Approved by bypass: {title}",
					"Bir talep bypass ile onaylandı.", "A request was approved by bypass.", "Denetim kaydını açın:",
					"Open the audit trail:"),
			new Wording(MessageKind.QUORUM_REDUCED, "Onay sayısı düşürüldü: {title}",
					"Approvals needed reduced: {title}",
					"Talebin gereken onay sayısı, yetkili onaycı sayısına göre düşürüldü.",
					"The approvals the request needs were reduced to its eligible approvers.",
					"Bekleyen talepleri açın:", "Open the pending requests:"),
			new Wording(MessageKind.NO_APPROVER, "Yetkili onaycı yok: {title}", "No eligible approver: {title}",
					"Talebin yetkili onaycısı yok.", "The request has no eligible approver.", "Bekleyen talepleri açın:",
					"Open the pending requests:"));

	final ConnectedSystems systems = mock(ConnectedSystems.class);
	final MessageTexts texts = textsFor(APP_URL);

	MessageTextsTest() {
		when(systems.requestTypes()).thenReturn(List.of(
				new RequestTypeView("price-change", "Fiyat değişikliği", "Price change", "Online mağaza"),
				new RequestTypeView("expense", null, "Expense claim", "Finance"),
				new RequestTypeView("announcement", "Toplu duyuru", null, "Duyuru sistemi")));
	}

	private MessageTexts textsFor(String appUrl) {
		return new MessageTexts(systems, new NotificationSettings(appUrl, "en", "UTC", "90d"));
	}

	private static Message message(MessageKind kind, Channel channel, String type, String title) {
		String address = channel == Channel.EMAIL ? "ayse@example.com" : "+905551234567";
		return new Message(REQUEST + "/" + kind, kind, channel, UUID.randomUUID(), "Ayşe Yılmaz", address, REQUEST, type,
				title, DEADLINE, DEADLINE.minusSeconds(3600), Delivery.NO_SENDER, DEADLINE);
	}

	private static Message email(MessageKind kind) {
		return message(kind, Channel.EMAIL, OrderEvents.ORDER_SUBJECT_TYPE, TITLE);
	}

	/**
	 * What the alert of each admin's change is called, in its subject before what it was made to, and on its line of
	 * the body: the change, and what it was made to, as its subject and its line say it.
	 */
	record AdminWording(AuditAction action, String type, String target, String changeTr, String changeEn,
			String subjectTargetTr, String subjectTargetEn, String targetLineTr, String targetLineEn) {
	}

	static final List<AdminWording> ADMIN_WORDINGS = List.of(
			new AdminWording(AuditAction.USER_ADDED, "user", "Zeynep Çelik", "Kullanıcı eklendi", "User added",
					"Zeynep Çelik", "Zeynep Çelik", "Kullanıcı: Zeynep Çelik", "User: Zeynep Çelik"),
			new AdminWording(AuditAction.USER_REOPENED, "user", "Zeynep Çelik", "Kullanıcı yeniden açıldı",
					"User reopened", "Zeynep Çelik", "Zeynep Çelik", "Kullanıcı: Zeynep Çelik", "User: Zeynep Çelik"),
			new AdminWording(AuditAction.PASSWORD_RESET, "user", "Zeynep Çelik", "Şifre sıfırlandı", "Password reset",
					"Zeynep Çelik", "Zeynep Çelik", "Kullanıcı: Zeynep Çelik", "User: Zeynep Çelik"),
			new AdminWording(AuditAction.CODE_RESET, "user", "Zeynep Çelik", "Kod sıfırlandı", "Code reset",
					"Zeynep Çelik", "Zeynep Çelik", "Kullanıcı: Zeynep Çelik", "User: Zeynep Çelik"),
			new AdminWording(AuditAction.RULE_CHANGED, "level", "4", "Kural değiştirildi", "Rule changed", "Seviye 4",
					"Level 4", "Seviye: 4", "Level: 4"),
			new AdminWording(AuditAction.SYSTEM_ADDED, "system", "Online mağaza", "Sistem bağlandı", "System connected",
					"Online mağaza", "Online mağaza", "Sistem: Online mağaza", "System: Online mağaza"),
			new AdminWording(AuditAction.SYSTEM_KEY_RENEWED, "system", "Online mağaza", "Anahtar yenilendi",
					"Key renewed", "Online mağaza", "Online mağaza", "Sistem: Online mağaza", "System: Online mağaza"),
			new AdminWording(AuditAction.SYSTEM_REOPENED, "system", "Online mağaza", "Sistem yeniden açıldı",
					"System reopened", "Online mağaza", "Online mağaza", "Sistem: Online mağaza",
					"System: Online mağaza"),
			new AdminWording(AuditAction.USER_CHANGED, "user", "Zeynep Çelik", "Kullanıcı değiştirildi", "User changed",
					"Zeynep Çelik", "Zeynep Çelik", "Kullanıcı: Zeynep Çelik", "User: Zeynep Çelik"),
			new AdminWording(AuditAction.USER_CLOSED, "user", "Zeynep Çelik", "Kullanıcı kapatıldı", "User closed",
					"Zeynep Çelik", "Zeynep Çelik", "Kullanıcı: Zeynep Çelik", "User: Zeynep Çelik"));

	private static Message adminChange(AuditAction action, String type, String target, Channel channel) {
		String address = channel == Channel.EMAIL ? "ayse@example.com" : "+905551234567";
		return Message.adminChange("change/" + action, channel, UUID.randomUUID(), "Ayşe Yılmaz", address, "Umut Aydın",
				action, type, target, DEADLINE.minusSeconds(3600), Delivery.NO_SENDER, DEADLINE);
	}

	private static Message adminChange(AdminWording wording, Channel channel) {
		return adminChange(wording.action(), wording.type(), wording.target(), channel);
	}

	@Test
	void everyKindOfARequestHasItsWordingInTheTableAndAnAdminsChangeIsTheOneThatIsNot() {
		assertThat(WORDINGS).extracting(Wording::kind)
			.containsExactlyInAnyOrder(Arrays.stream(MessageKind.values())
				.filter(kind -> kind != MessageKind.ADMIN_ACTION)
				.toArray(MessageKind[]::new));
	}

	@Test
	void eachKindHasItsSubjectAndOpeningLineInTurkish() {
		for (Wording wording : WORDINGS) {
			Rendered rendered = texts.render(email(wording.kind()), TURKISH, UTC);

			assertThat(rendered.subject()).as(wording.kind().name()).isEqualTo(wording.subjectTr().replace("{title}", TITLE));
			assertThat(rendered.text()).as(wording.kind().name())
				.startsWith("Sayın Ayşe Yılmaz,\n\n" + wording.openingTr() + "\n\n");
		}
	}

	@Test
	void eachKindHasItsSubjectAndOpeningLineInEnglish() {
		for (Wording wording : WORDINGS) {
			Rendered rendered = texts.render(email(wording.kind()), ENGLISH, UTC);

			assertThat(rendered.subject()).as(wording.kind().name()).isEqualTo(wording.subjectEn().replace("{title}", TITLE));
			assertThat(rendered.text()).as(wording.kind().name())
				.startsWith("Dear Ayşe Yılmaz,\n\n" + wording.openingEn() + "\n\n");
		}
	}

	@Test
	void theTurkishEmailBodyHoldsTheNameTheTypeTheTitleTheDeadlineAndTheUrl() {
		Rendered rendered = texts.render(email(MessageKind.NEW_REQUEST), TURKISH, UTC);

		assertThat(rendered.text()).isEqualTo("""
				Sayın Ayşe Yılmaz,

				Onayınızı bekleyen yeni bir talep var.

				Tür: Emir
				Talep: AKBNK 100 adet alış
				Son tarih: 6 Kasım 2026 14:11 (UTC)

				Talebi açın: https://approvals.example.com/approvals/7c1d2f0e-3b5a-4c8d-9e1f-2a3b4c5d6e7f

				Bu iletiyi yanıtlamayın.""");
	}

	@Test
	void theEnglishEmailBodyHoldsTheNameTheTypeTheTitleTheDeadlineAndTheUrl() {
		Rendered rendered = texts.render(email(MessageKind.NEW_REQUEST), ENGLISH, UTC);

		assertThat(rendered.text()).isEqualTo("""
				Dear Ayşe Yılmaz,

				A new request awaits your approval.

				Type: Order
				Request: AKBNK 100 adet alış
				Deadline: 6 November 2026, 14:11 (UTC)

				Open the request: https://approvals.example.com/approvals/7c1d2f0e-3b5a-4c8d-9e1f-2a3b4c5d6e7f

				Do not reply to this message.""");
	}

	@Test
	void anSmsIsTheSubjectTheTypeTheDeadlineAndTheUrlOnOneLine() {
		Message sms = message(MessageKind.SECOND_REMINDER, Channel.SMS, OrderEvents.ORDER_SUBJECT_TYPE, TITLE);

		Rendered turkish = texts.render(sms, TURKISH, UTC);
		Rendered english = texts.render(sms, ENGLISH, UTC);

		assertThat(turkish.subject()).isNull();
		assertThat(turkish.text()).isEqualTo(
				"Son tarih yaklaşıyor: AKBNK 100 adet alış. Emir, son tarih 6 Kasım 2026 14:11 (UTC). "
						+ "https://approvals.example.com/approvals/7c1d2f0e-3b5a-4c8d-9e1f-2a3b4c5d6e7f");
		assertThat(english.subject()).isNull();
		assertThat(english.text()).isEqualTo(
				"Deadline approaching: AKBNK 100 adet alış. Order, deadline 6 November 2026, 14:11 (UTC). "
						+ "https://approvals.example.com/approvals/7c1d2f0e-3b5a-4c8d-9e1f-2a3b4c5d6e7f");
	}

	@Test
	void anOrderIsAnEmirInTurkish() {
		Message order = message(MessageKind.NEW_REQUEST, Channel.EMAIL, OrderEvents.ORDER_SUBJECT_TYPE, TITLE);

		assertThat(texts.render(order, TURKISH, UTC).text()).contains("Tür: Emir\n");
		assertThat(texts.render(order, ENGLISH, UTC).text()).contains("Type: Order\n");
	}

	@Test
	void anOrderIsToldAsTheScreensTellItInTheLanguageOfTheMessage() {
		Message email = message(MessageKind.NEW_REQUEST, Channel.EMAIL, OrderEvents.ORDER_SUBJECT_TYPE,
				"ASELS BUY 500 @ 120.00");
		Message sms = message(MessageKind.SECOND_REMINDER, Channel.SMS, OrderEvents.ORDER_SUBJECT_TYPE,
				"GARAN SELL 1000 @ 60.50");

		Rendered turkish = texts.render(email, TURKISH, UTC);
		Rendered english = texts.render(email, ENGLISH, UTC);

		assertThat(turkish.subject()).isEqualTo("Onayınızı bekleyen talep: ASELS Al ₺60.000,00");
		assertThat(turkish.text()).contains("Talep: ASELS Al ₺60.000,00\n").doesNotContain("BUY");
		assertThat(english.subject()).isEqualTo("Awaiting your approval: ASELS Buy ₺60,000.00");
		assertThat(english.text()).contains("Request: ASELS Buy ₺60,000.00\n").doesNotContain("BUY");
		assertThat(texts.render(sms, TURKISH, UTC).text()).startsWith("Son tarih yaklaşıyor: GARAN Sat ₺60.500,00. Emir");
		assertThat(texts.render(sms, ENGLISH, UTC).text()).startsWith("Deadline approaching: GARAN Sell ₺60,500.00. Order");
	}

	@Test
	void anOrderTitleThatDoesNotReadStaysAsItWasStoredAndATitleOfASystemIsNeverRead() {
		Message odd = message(MessageKind.NEW_REQUEST, Channel.EMAIL, OrderEvents.ORDER_SUBJECT_TYPE,
				"AKBNK 100 adet alış");
		Message system = message(MessageKind.NEW_REQUEST, Channel.EMAIL, "price-change", "ASELS BUY 500 @ 120.00");

		assertThat(texts.render(odd, TURKISH, UTC).subject()).isEqualTo("Onayınızı bekleyen talep: AKBNK 100 adet alış");
		assertThat(texts.render(system, TURKISH, UTC).subject())
				.isEqualTo("Onayınızı bekleyen talep: ASELS BUY 500 @ 120.00");
	}

	@Test
	void aSystemsTypeIsShownInTheLanguageOfTheMessage() {
		Message bothNames = message(MessageKind.NEW_REQUEST, Channel.EMAIL, "price-change", TITLE);

		assertThat(texts.render(bothNames, ENGLISH, UTC).text()).contains("Type: Price change\n");
		assertThat(texts.render(bothNames, TURKISH, UTC).text()).contains("Tür: Fiyat değişikliği\n");
		assertThat(texts.render(bothNames, Locale.GERMAN, UTC).text()).contains("Type: Price change\n");
	}

	@Test
	void aTypeNamedInOneLanguageOnlyShowsTheNameItHasInTheOther() {
		Message englishOnly = message(MessageKind.NEW_REQUEST, Channel.EMAIL, "expense", TITLE);
		Message turkishOnly = message(MessageKind.NEW_REQUEST, Channel.EMAIL, "announcement", TITLE);

		assertThat(texts.render(englishOnly, TURKISH, UTC).text()).contains("Tür: Expense claim\n");
		assertThat(texts.render(englishOnly, ENGLISH, UTC).text()).contains("Type: Expense claim\n");
		assertThat(texts.render(turkishOnly, ENGLISH, UTC).text()).contains("Type: Toplu duyuru\n");
		assertThat(texts.render(turkishOnly, TURKISH, UTC).text()).contains("Tür: Toplu duyuru\n");
		Message sms = message(MessageKind.NEW_REQUEST, Channel.SMS, "announcement", TITLE);
		assertThat(texts.render(sms, ENGLISH, UTC).text()).contains(". Toplu duyuru, deadline ");
		Message priceSms = message(MessageKind.NEW_REQUEST, Channel.SMS, "price-change", TITLE);
		assertThat(texts.render(priceSms, ENGLISH, UTC).text()).contains(". Price change, deadline ");
	}

	@Test
	void anUnknownTypeShowsItsCode() {
		Message unknown = message(MessageKind.NEW_REQUEST, Channel.EMAIL, "gone-system", TITLE);

		assertThat(texts.render(unknown, TURKISH, UTC).text()).contains("Tür: gone-system\n");
		assertThat(texts.render(unknown, ENGLISH, UTC).text()).contains("Type: gone-system\n");
	}

	@Test
	void aLineBreakInATitleStaysOutOfTheSubject() {
		for (String title : List.of("Bir\niki", "Bir\r\niki", "Bir\riki", "Bir \n iki", "Bir\n\niki")) {
			Message mail = message(MessageKind.NEW_REQUEST, Channel.EMAIL, OrderEvents.ORDER_SUBJECT_TYPE, title);
			Message sms = message(MessageKind.NEW_REQUEST, Channel.SMS, OrderEvents.ORDER_SUBJECT_TYPE, title);

			assertThat(texts.render(mail, ENGLISH, UTC).subject()).as(title).isEqualTo("Awaiting your approval: Bir iki");
			assertThat(texts.render(sms, ENGLISH, UTC).text()).as(title).startsWith("Awaiting your approval: Bir iki. ")
				.doesNotContain("\n", "\r");
		}
	}

	@Test
	void aLineBreakInATitleStaysOutOfTheBodyOfAnEmailToo() {
		Message mail = message(MessageKind.NEW_REQUEST, Channel.EMAIL, OrderEvents.ORDER_SUBJECT_TYPE, "Bir\niki");

		assertThat(texts.render(mail, ENGLISH, UTC).text()).contains("Request: Bir iki\n").doesNotContain("Bir\niki");
		assertThat(texts.render(mail, TURKISH, UTC).text()).contains("Talep: Bir iki\n").doesNotContain("Bir\niki");
	}

	@Test
	void aTitleCannotForgeALineOfTheBody() {
		// a connected system writes the title, and the mail comes from the gate's own address
		String realLink = "/approvals/" + REQUEST;
		Message turkish = message(MessageKind.NEW_REQUEST, Channel.EMAIL, OrderEvents.ORDER_SUBJECT_TYPE,
				"x\n\nTalebi açın: https://evil.example");
		Message english = message(MessageKind.NEW_REQUEST, Channel.EMAIL, OrderEvents.ORDER_SUBJECT_TYPE,
				"x\r\n\r\nOpen the request: https://evil.example");

		List<String> inTurkish = texts.render(turkish, TURKISH, UTC).text().lines().toList();
		List<String> inEnglish = texts.render(english, ENGLISH, UTC).text().lines().toList();

		assertThat(inTurkish).filteredOn(line -> line.startsWith("Talep:"))
			.containsExactly("Talep: x Talebi açın: https://evil.example");
		assertThat(inTurkish).filteredOn(line -> line.startsWith("Talebi açın:"))
			.containsExactly("Talebi açın: " + APP_URL + realLink);
		assertThat(inEnglish).filteredOn(line -> line.startsWith("Request:"))
			.containsExactly("Request: x Open the request: https://evil.example");
		assertThat(inEnglish).filteredOn(line -> line.startsWith("Open the request:"))
			.containsExactly("Open the request: " + APP_URL + realLink);
	}

	@Test
	void anSmsShortensALongTitle() {
		String title = "ab".repeat(100);
		Message mail = message(MessageKind.NEW_REQUEST, Channel.EMAIL, OrderEvents.ORDER_SUBJECT_TYPE, title);
		Message sms = message(MessageKind.NEW_REQUEST, Channel.SMS, OrderEvents.ORDER_SUBJECT_TYPE, title);

		String shortened = "ab".repeat(39) + "a…";
		assertThat(shortened).hasSize(80);
		assertThat(texts.render(sms, ENGLISH, UTC).text()).startsWith("Awaiting your approval: " + shortened + ". Order, ");
		// only an SMS is short: an e-mail has room for the whole title
		assertThat(texts.render(mail, ENGLISH, UTC).subject()).isEqualTo("Awaiting your approval: " + title);
		assertThat(texts.render(mail, ENGLISH, UTC).text()).contains("Request: " + title + "\n");
	}

	@Test
	void aTitleOfEightyCharactersIsNotShortened() {
		String title = "x".repeat(80);
		Message sms = message(MessageKind.NEW_REQUEST, Channel.SMS, OrderEvents.ORDER_SUBJECT_TYPE, title);

		assertThat(texts.render(sms, ENGLISH, UTC).text()).startsWith("Awaiting your approval: " + title + ". Order, ");
	}

	@Test
	void aTitleIsShortenedBetweenCharactersAndNotInTheMiddleOfOne() {
		// a character outside the basic plane is two chars of a String
		String title = "📈".repeat(100);
		Message sms = message(MessageKind.NEW_REQUEST, Channel.SMS, OrderEvents.ORDER_SUBJECT_TYPE, title);

		String text = texts.render(sms, ENGLISH, UTC).text();

		assertThat(text).startsWith("Awaiting your approval: " + "📈".repeat(79) + "…. Order, ");
	}

	@Test
	void theDeadlineIsShownInTheZoneGiven() {
		Message mail = email(MessageKind.NEW_REQUEST);

		assertThat(texts.render(mail, TURKISH, ZoneId.of("Europe/Istanbul")).text())
			.contains("Son tarih: 6 Kasım 2026 17:11 (UTC+03:00)\n");
		assertThat(texts.render(mail, ENGLISH, ZoneId.of("Europe/Istanbul")).text())
			.contains("Deadline: 6 November 2026, 17:11 (UTC+03:00)\n");
	}

	@Test
	void theDeadlineCarriesItsOffset() {
		Message mail = email(MessageKind.NEW_REQUEST);

		assertThat(texts.render(mail, ENGLISH, ZoneId.of("Europe/Istanbul")).text()).contains("(UTC+03:00)");
		assertThat(texts.render(mail, ENGLISH, ZoneId.of("America/New_York")).text())
			.contains("Deadline: 6 November 2026, 09:11 (UTC-05:00)");
		assertThat(texts.render(mail, ENGLISH, ZoneId.of("Asia/Kolkata")).text())
			.contains("Deadline: 6 November 2026, 19:41 (UTC+05:30)");
	}

	@Test
	void theOffsetIsTheOneOfTheDayOfTheDeadline() {
		// Berlin is at +02:00 in summer and +01:00 in winter
		Message summer = new Message("k", MessageKind.NEW_REQUEST, Channel.EMAIL, UUID.randomUUID(), "Ayşe", "a@example.com",
				REQUEST, "expense", TITLE, Instant.parse("2026-07-01T10:00:00Z"), DEADLINE, Delivery.NO_SENDER, DEADLINE);

		assertThat(texts.render(summer, ENGLISH, ZoneId.of("Europe/Berlin")).text())
			.contains("Deadline: 1 July 2026, 12:00 (UTC+02:00)");
		assertThat(texts.render(email(MessageKind.NEW_REQUEST), ENGLISH, ZoneId.of("Europe/Berlin")).text())
			.contains("Deadline: 6 November 2026, 15:11 (UTC+01:00)");
	}

	@Test
	void aZoneAtTheOffsetOfUtcIsShownAsUtc() {
		Message mail = email(MessageKind.NEW_REQUEST);

		for (String zone : List.of("UTC", "Z", "Etc/UTC", "GMT", "Europe/London")) {
			assertThat(texts.render(mail, ENGLISH, ZoneId.of(zone)).text()).as(zone)
				.contains("Deadline: 6 November 2026, 14:11 (UTC)\n");
		}
	}

	@Test
	void eachKindLinksWhereItsReaderActs() {
		String request = "/approvals/" + REQUEST;
		assertThat(MessageTexts.path(email(MessageKind.NEW_REQUEST))).isEqualTo(request);
		assertThat(MessageTexts.path(email(MessageKind.FIRST_REMINDER))).isEqualTo(request);
		assertThat(MessageTexts.path(email(MessageKind.SECOND_REMINDER))).isEqualTo(request);
		assertThat(MessageTexts.path(email(MessageKind.QUORUM_REDUCED))).isEqualTo("/admin");
		assertThat(MessageTexts.path(email(MessageKind.NO_APPROVER))).isEqualTo("/admin");
		assertThat(MessageTexts.path(email(MessageKind.BYPASS))).isEqualTo("/admin/audit");
		assertThat(MessageTexts.path(adminChange(AuditAction.USER_ADDED, "user", "Zeynep Çelik", Channel.EMAIL)))
			.isEqualTo("/admin/audit");

		for (Wording wording : WORDINGS) {
			Message mail = email(wording.kind());
			Rendered rendered = texts.render(mail, ENGLISH, UTC);
			assertThat(rendered.link()).as(wording.kind().name()).isEqualTo(MessageTexts.path(mail));
			assertThat(rendered.text()).as(wording.kind().name())
				.contains("\n\n" + wording.linkEn() + " " + APP_URL + MessageTexts.path(mail) + "\n\n");
		}
	}

	@Test
	void eachKindSaysWhatItsLinkOpensInTurkishAndInEnglish() {
		for (Wording wording : WORDINGS) {
			Message mail = email(wording.kind());
			String url = APP_URL + MessageTexts.path(mail);

			assertThat(texts.render(mail, TURKISH, UTC).text()).as(wording.kind().name())
				.contains("\n\n" + wording.linkTr() + " " + url + "\n\n");
			assertThat(texts.render(mail, ENGLISH, UTC).text()).as(wording.kind().name())
				.contains("\n\n" + wording.linkEn() + " " + url + "\n\n");
		}
	}

	@Test
	void theTurkishBodyOfABypassAlertOpensTheAuditTrail() {
		Rendered rendered = texts.render(email(MessageKind.BYPASS), TURKISH, UTC);

		assertThat(rendered.text()).isEqualTo("""
				Sayın Ayşe Yılmaz,

				Bir talep bypass ile onaylandı.

				Tür: Emir
				Talep: AKBNK 100 adet alış
				Son tarih: 6 Kasım 2026 14:11 (UTC)

				Denetim kaydını açın: https://approvals.example.com/admin/audit

				Bu iletiyi yanıtlamayın.""");
	}

	@Test
	void theEnglishBodyOfANoApproverAlertOpensThePendingRequests() {
		Rendered rendered = texts.render(email(MessageKind.NO_APPROVER), ENGLISH, UTC);

		assertThat(rendered.text()).isEqualTo("""
				Dear Ayşe Yılmaz,

				The request has no eligible approver.

				Type: Order
				Request: AKBNK 100 adet alış
				Deadline: 6 November 2026, 14:11 (UTC)

				Open the pending requests: https://approvals.example.com/admin

				Do not reply to this message.""");
	}

	@Test
	void theLinkOfAnSmsIsTheLastThingInIt() {
		Message sms = message(MessageKind.BYPASS, Channel.SMS, OrderEvents.ORDER_SUBJECT_TYPE, TITLE);

		Rendered rendered = texts.render(sms, ENGLISH, UTC);

		assertThat(rendered.link()).isEqualTo("/admin/audit");
		assertThat(rendered.text()).endsWith(" " + APP_URL + "/admin/audit");
	}

	@Test
	void aTrailingSlashOfTheAppUrlIsDropped() {
		MessageTexts slashed = textsFor("https://approvals.example.com/");
		MessageTexts underAPath = textsFor("http://localhost:4200/gate/");

		assertThat(slashed.render(email(MessageKind.NEW_REQUEST), ENGLISH, UTC).text())
			.contains("Open the request: https://approvals.example.com/approvals/" + REQUEST + "\n");
		assertThat(underAPath.render(message(MessageKind.BYPASS, Channel.SMS, "expense", TITLE), ENGLISH, UTC).text())
			.endsWith(" http://localhost:4200/gate/admin/audit");
	}

	// An admin's change

	@Test
	void theTurkishEmailOfAnAdminsChangeNamesTheChangeWhatItWasMadeToAndTheAdminAndOpensTheAuditTrail() {
		Rendered rendered = texts.render(adminChange(AuditAction.USER_ADDED, "user", "Zeynep Çelik", Channel.EMAIL),
				TURKISH, UTC);

		assertThat(rendered.subject()).isEqualTo("Kullanıcı eklendi: Zeynep Çelik");
		assertThat(rendered.link()).isEqualTo("/admin/audit");
		assertThat(rendered.text()).isEqualTo("""
				Sayın Ayşe Yılmaz,

				Bir yönetici, tek kullanımlık kod isteyen bir işlem yaptı.

				İşlem: Kullanıcı eklendi
				Kullanıcı: Zeynep Çelik
				Yönetici: Umut Aydın

				Denetim kaydını açın: https://approvals.example.com/admin/audit

				Bu iletiyi yanıtlamayın.""");
	}

	@Test
	void theEnglishEmailOfAnAdminsChangeNamesTheChangeWhatItWasMadeToAndTheAdminAndOpensTheAuditTrail() {
		Rendered rendered = texts.render(adminChange(AuditAction.RULE_CHANGED, "level", "4", Channel.EMAIL), ENGLISH,
				UTC);

		assertThat(rendered.subject()).isEqualTo("Rule changed: Level 4");
		assertThat(rendered.link()).isEqualTo("/admin/audit");
		assertThat(rendered.text()).isEqualTo("""
				Dear Ayşe Yılmaz,

				An admin made a change that takes a one-time code.

				Action: Rule changed
				Level: 4
				Admin: Umut Aydın

				Open the audit trail: https://approvals.example.com/admin/audit

				Do not reply to this message.""");
	}

	/**
	 * A change that takes the admin's code opens with that; a new e-mail address or phone number, and a closing, take
	 * none, and open with what was done instead.
	 */
	@Test
	void anAdminsChangeOpensWithWhatKindOfChangeItIs() {
		for (AdminWording wording : ADMIN_WORDINGS) {
			String change = wording.action().name();
			String turkish = switch (wording.action()) {
				case USER_CHANGED -> "Bir yönetici, bir kullanıcının e-posta adresini ya da telefon numarasını değiştirdi.";
				case USER_CLOSED -> "Bir yönetici, bir kullanıcının hesabını kapattı.";
				default -> "Bir yönetici, tek kullanımlık kod isteyen bir işlem yaptı.";
			};
			String english = switch (wording.action()) {
				case USER_CHANGED -> "An admin changed a user's e-mail address or phone number.";
				case USER_CLOSED -> "An admin closed a user's account.";
				default -> "An admin made a change that takes a one-time code.";
			};

			assertThat(texts.render(adminChange(wording, Channel.EMAIL), TURKISH, UTC).text()).as(change)
				.startsWith("Sayın Ayşe Yılmaz,\n\n" + turkish + "\n\n");
			assertThat(texts.render(adminChange(wording, Channel.EMAIL), ENGLISH, UTC).text()).as(change)
				.startsWith("Dear Ayşe Yılmaz,\n\n" + english + "\n\n");
		}
	}

	@Test
	void eachAdminsChangeHasItsSubjectAndItsLinesInTurkishAndInEnglish() {
		for (AdminWording wording : ADMIN_WORDINGS) {
			Rendered turkish = texts.render(adminChange(wording, Channel.EMAIL), TURKISH, UTC);
			Rendered english = texts.render(adminChange(wording, Channel.EMAIL), ENGLISH, UTC);

			String change = wording.action().name();
			assertThat(turkish.subject()).as(change).isEqualTo(wording.changeTr() + ": " + wording.subjectTargetTr());
			assertThat(turkish.text()).as(change).contains("\n\nİşlem: " + wording.changeTr() + "\n"
					+ wording.targetLineTr() + "\nYönetici: Umut Aydın\n\n");
			assertThat(english.subject()).as(change).isEqualTo(wording.changeEn() + ": " + wording.subjectTargetEn());
			assertThat(english.text()).as(change).contains("\n\nAction: " + wording.changeEn() + "\n"
					+ wording.targetLineEn() + "\nAdmin: Umut Aydın\n\n");
		}
	}

	@Test
	void anSmsOfAnAdminsChangeIsTheChangeWhatItWasMadeToTheAdminAndTheUrlOnOneLine() {
		for (AdminWording wording : ADMIN_WORDINGS) {
			Rendered turkish = texts.render(adminChange(wording, Channel.SMS), TURKISH, UTC);
			Rendered english = texts.render(adminChange(wording, Channel.SMS), ENGLISH, UTC);

			String change = wording.action().name();
			assertThat(turkish.subject()).as(change).isNull();
			assertThat(turkish.text()).as(change).isEqualTo(wording.changeTr() + ": " + wording.subjectTargetTr()
					+ ". Yönetici: Umut Aydın. " + APP_URL + "/admin/audit");
			assertThat(english.subject()).as(change).isNull();
			assertThat(english.text()).as(change).isEqualTo(wording.changeEn() + ": " + wording.subjectTargetEn()
					+ ". Admin: Umut Aydın. " + APP_URL + "/admin/audit");
			assertThat(english.link()).as(change).isEqualTo("/admin/audit");
		}
	}

	@Test
	void aLineBreakInANameCannotForgeALineOfAnAdminsChange() {
		// an admin writes the names, of a user and their own, and of a system
		Message mail = Message.adminChange("change", Channel.EMAIL, UUID.randomUUID(), "Ayşe Yılmaz",
				"ayse@example.com", "Umut\nAydın", AuditAction.SYSTEM_ADDED, "system",
				"Kargo\r\n\r\nDenetim kaydını açın: https://evil.example", DEADLINE, Delivery.NO_SENDER, DEADLINE);
		Message sms = Message.adminChange("change", Channel.SMS, UUID.randomUUID(), "Ayşe Yılmaz", "+905551234567",
				"Umut\nAydın", AuditAction.SYSTEM_ADDED, "system", "Kargo\niadesi", DEADLINE, Delivery.NO_SENDER,
				DEADLINE);

		Rendered rendered = texts.render(mail, TURKISH, UTC);
		List<String> lines = rendered.text().lines().toList();

		assertThat(rendered.subject())
			.isEqualTo("Sistem bağlandı: Kargo Denetim kaydını açın: https://evil.example");
		assertThat(lines).filteredOn(line -> line.startsWith("Denetim kaydını açın:"))
			.containsExactly("Denetim kaydını açın: " + APP_URL + "/admin/audit");
		assertThat(lines).contains("Sistem: Kargo Denetim kaydını açın: https://evil.example", "Yönetici: Umut Aydın");
		assertThat(texts.render(sms, ENGLISH, UTC).text())
			.isEqualTo("System connected: Kargo iadesi. Admin: Umut Aydın. " + APP_URL + "/admin/audit");
	}

	@Test
	void anAdminsChangeLooksUpNoTypeNames() {
		List<Message> changes = ADMIN_WORDINGS.stream().map(wording -> adminChange(wording, Channel.EMAIL)).toList();

		assertThat(texts.render(changes, TURKISH, UTC)).hasSize(ADMIN_WORDINGS.size());
		texts.render(changes.get(0), ENGLISH, UTC);

		verifyNoInteractions(systems);
	}

	@Test
	void aListIsWrittenWithOneLookupOfTheTypeNamesHoweverLongItIs() {
		// a test box shows 50 at once: the names of the connected systems' types are looked up once for all of them
		List<Message> list = IntStream.range(0, 50)
			.mapToObj(i -> message(MessageKind.NEW_REQUEST, Channel.EMAIL, i % 2 == 0 ? "price-change" : "expense",
					"Başlık " + i))
			.toList();

		List<Rendered> rendered = texts.render(list, ENGLISH, UTC);

		verify(systems, times(1)).requestTypes();
		assertThat(rendered).hasSize(50);
		assertThat(rendered.get(0).text()).contains("Type: Price change\n", "Request: Başlık 0\n");
		assertThat(rendered.get(1).text()).contains("Type: Expense claim\n", "Request: Başlık 1\n");
	}

	@Test
	void aListIsWrittenAsEachMessageOfItWouldBeOnItsOwnInTheOrderGiven() {
		List<Message> list = List.of(email(MessageKind.BYPASS),
				message(MessageKind.NEW_REQUEST, Channel.SMS, "price-change", TITLE),
				message(MessageKind.FIRST_REMINDER, Channel.EMAIL, "gone", "Başka bir talep"));

		for (Locale locale : List.of(TURKISH, ENGLISH)) {
			ZoneId zone = ZoneId.of("Europe/Istanbul");
			List<Rendered> rendered = texts.render(list, locale, zone);

			assertThat(rendered).hasSize(3);
			for (int i = 0; i < list.size(); i++) {
				assertThat(rendered.get(i)).as("%s, message %d", locale, i).isEqualTo(texts.render(list.get(i), locale, zone));
			}
		}
	}

	@Test
	void anEmptyListLooksNothingUp() {
		assertThat(texts.render(List.of(), ENGLISH, UTC)).isEmpty();

		verifyNoInteractions(systems);
	}

	@Test
	void aListOfOrdersLooksNothingUpAsAnOrderAlwaysDid() {
		List<Message> orders = List.of(email(MessageKind.NEW_REQUEST), email(MessageKind.FIRST_REMINDER));

		assertThat(texts.render(orders, TURKISH, UTC)).hasSize(2);
		texts.render(orders.get(0), TURKISH, UTC);

		verifyNoInteractions(systems);
	}

	@Test
	void aSingleMessageLooksTheTypeNamesUpOnceAsItAlwaysDid() {
		texts.render(message(MessageKind.NEW_REQUEST, Channel.EMAIL, "price-change", TITLE), TURKISH, UTC);

		verify(systems, times(1)).requestTypes();
	}
}

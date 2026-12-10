package io.github.dmlpyunus.approvalsystem.notification;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static io.github.dmlpyunus.approvalsystem.integration.DemoSystems.ANNOUNCEMENTS_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import io.github.dmlpyunus.approvalsystem.DemoCodes;
import io.github.dmlpyunus.approvalsystem.DemoLogin;
import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The test mailbox and phone, read the way the web app reads them, logged in as the demo people: what a new request
 * leaves in an approver's boxes in the language and zone the screen asks for, what is unread, who may read which
 * message, and who may not read any. The demo data is on, no mail host is set and nothing sends, so every message stays
 * where it was written. The database is shared with the other tests: a test looks for the message of its own request,
 * and counts only against what it counted before.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class InboxTests {

	static final String PHONE = "+905550000123";
	static final String DEFAULT_FROM = "Multi-Level Approval System <no-reply@example.com>";
	static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

	@Autowired MockMvcTester mvc;
	@Autowired MessageRepository messages;
	@Autowired TransactionTemplate transactions;

	DemoLogin demo;

	@BeforeEach
	void setUp() {
		demo = new DemoLogin(mvc);
	}

	// What a request leaves in an approver's boxes

	@Test
	void anApproversEmailBoxHoldsTheNewRequestInTurkishAndEnglishWithTheDeadlineInTheZoneAsked() {
		Instant before = Instant.now();
		String id = announce(4);

		Map<String, Object> turkish = awaitMessage("approver4", "email", "?lang=tr&zone=Europe/Istanbul", id);
		Map<String, Object> english = awaitMessage("approver4", "email", "?lang=en&zone=Europe/Istanbul", id);

		Instant deadline = deadlineOf(id);
		String inTurkish = DateTimeFormatter.ofPattern("d MMMM uuuu HH:mm", Locale.forLanguageTag("tr"))
			.format(deadline.atZone(ISTANBUL));
		String inEnglish = DateTimeFormatter.ofPattern("d MMMM uuuu, HH:mm", Locale.ENGLISH)
			.format(deadline.atZone(ISTANBUL));
		assertThat(turkish.get("subject")).isEqualTo("Onayınızı bekleyen talep: Bakım duyurusu");
		assertThat(text(turkish)).startsWith("Sayın Mert Kaya,\n\nOnayınızı bekleyen yeni bir talep var.\n\n")
			.contains("Tür: Toplu duyuru\n", "Talep: Bakım duyurusu\n", "Son tarih: " + inTurkish + " (UTC+03:00)\n",
					"Talebi açın: ", "/approvals/" + id + "\n");
		assertThat(english.get("subject")).isEqualTo("Awaiting your approval: Bakım duyurusu");
		assertThat(text(english)).startsWith("Dear Mert Kaya,\n\nA new request awaits your approval.\n\n")
			.contains("Type: Mass announcement\n", "Request: Bakım duyurusu\n", "Deadline: " + inEnglish + " (UTC+03:00)\n",
					"Open the request: ", "/approvals/" + id + "\n");

		// the same message in both: who it is from and to, when, and where it opens
		for (Map<String, Object> shown : List.of(turkish, english)) {
			assertThat(shown.get("id")).isEqualTo(turkish.get("id"));
			assertThat(shown.get("read")).isEqualTo(false);
			assertThat(shown.get("from")).isEqualTo(DEFAULT_FROM);
			assertThat(shown.get("to")).isEqualTo("Mert Kaya <approver4@example.com>");
			assertThat(shown.get("link")).isEqualTo("/approvals/" + id);
			assertThat(Instant.parse((String) shown.get("at"))).isBetween(before, Instant.now());
		}
	}

	@Test
	void theLanguageIsEnglishAndTheZoneIsUtcUnlessAskedOtherwise() {
		String id = announce(4);

		Map<String, Object> shown = awaitMessage("approver4", "email", "", id);

		String deadline = DateTimeFormatter.ofPattern("d MMMM uuuu, HH:mm", Locale.ENGLISH)
			.format(deadlineOf(id).atZone(ZoneId.of("UTC")));
		assertThat(shown.get("subject")).isEqualTo("Awaiting your approval: Bakım duyurusu");
		assertThat(text(shown)).contains("Deadline: " + deadline + " (UTC)\n");
	}

	@Test
	void anApproversPhoneHoldsTheSms() {
		String id = announce(4);

		Map<String, Object> sms = awaitMessage("approver4", "sms", "?lang=tr&zone=Europe/Istanbul", id);

		String deadline = DateTimeFormatter.ofPattern("d MMMM uuuu HH:mm", Locale.forLanguageTag("tr"))
			.format(deadlineOf(id).atZone(ISTANBUL));
		// a text has no sender and no subject, and goes to the phone number
		assertThat(sms.get("from")).isNull();
		assertThat(sms.get("subject")).isNull();
		assertThat(sms.get("to")).isEqualTo("+905550000014");
		assertThat(sms.get("read")).isEqualTo(false);
		assertThat(sms.get("link")).isEqualTo("/approvals/" + id);
		assertThat(text(sms)).startsWith("Onayınızı bekleyen talep: Bakım duyurusu. Toplu duyuru, son tarih " + deadline
				+ " (UTC+03:00). ").endsWith("/approvals/" + id);
		// the other person's text is not in this one's phone, and level 3 has no phone for this request at all
		assertThat(find("approver3", "sms", "", id)).isEmpty();
	}

	@Test
	void aMessageIsListedWhateverItsDelivery() {
		Added approver = addUser("APPROVER", 3, "Teslimat Onaycı");
		try {
			UUID request = UUID.randomUUID();
			Instant now = Instant.now();
			transactions.executeWithoutResult(status -> {
				for (Delivery delivery : Delivery.values()) {
					messages.addIfNew(new Message(request + "/" + delivery, MessageKind.NEW_REQUEST, Channel.EMAIL,
							approver.uuid(), "Teslimat Onaycı", approver.email(), request, "announcement",
							"Teslimat " + delivery, now.plus(Duration.ofMinutes(15)), now.minusSeconds(delivery.ordinal()),
							delivery, now.plus(Duration.ofMinutes(15))));
				}
			});

			List<String> subjects = JsonPath.read(body(demo.as(approver.username(), mvc.get().uri("/api/inbox/email"))),
					"$[*].subject");

			// sent or not, failed, dropped or never tried: it was written for the person, and the box shows it
			assertThat(Delivery.values()).hasSizeGreaterThan(3);
			assertThat(subjects).hasSize(Delivery.values().length);
			for (Delivery delivery : Delivery.values()) {
				assertThat(subjects).contains("Awaiting your approval: Teslimat " + delivery);
			}
		}
		finally {
			closeUser(approver);
		}
	}

	@Test
	void theListHoldsFiftyMessagesAtMostTheNewestFirst() {
		Added approver = addUser("APPROVER", 3, "Elli Onaycı");
		try {
			UUID request = UUID.randomUUID();
			Instant now = Instant.now();
			transactions.executeWithoutResult(status -> {
				for (int i = 0; i < 55; i++) {
					messages.addIfNew(new Message(request + "/" + i, MessageKind.NEW_REQUEST, Channel.EMAIL, approver.uuid(),
							"Elli Onaycı", approver.email(), request, "announcement", "Talep " + i,
							now.plus(Duration.ofMinutes(15)), now.minusSeconds(i), Delivery.NO_SENDER,
							now.plus(Duration.ofMinutes(15))));
				}
			});

			List<String> subjects = JsonPath.read(body(demo.as(approver.username(), mvc.get().uri("/api/inbox/email"))),
					"$[*].subject");
			List<String> times = JsonPath.read(body(demo.as(approver.username(), mvc.get().uri("/api/inbox/email"))),
					"$[*].at");

			// the newest 50 of 55: the 0th is the newest, the five oldest are left out
			assertThat(subjects).hasSize(50);
			assertThat(subjects.get(0)).isEqualTo("Awaiting your approval: Talep 0");
			assertThat(subjects.get(49)).isEqualTo("Awaiting your approval: Talep 49");
			assertThat(subjects).doesNotContain("Awaiting your approval: Talep 50");
			List<Instant> instants = times.stream().map(Instant::parse).toList();
			assertThat(instants).isSortedAccordingTo(Comparator.reverseOrder());
		}
		finally {
			closeUser(approver);
		}
	}

	// Unread

	@Test
	void unreadCountsOnlyTheFiftyThatEachBoxListsSoThatOpeningThemAllLeavesNothingUnread() {
		Added approver = addUser("APPROVER", 3, "Elli Beş Onaycı");
		try {
			UUID request = UUID.randomUUID();
			Instant now = Instant.now();
			transactions.executeWithoutResult(status -> {
				for (int i = 0; i < 55; i++) {
					for (Channel channel : Channel.values()) {
						messages.addIfNew(new Message(request + "/" + i, MessageKind.NEW_REQUEST, channel, approver.uuid(),
								"Elli Beş Onaycı", channel == Channel.EMAIL ? approver.email() : PHONE, request,
								"announcement", "Talep " + i, now.plus(Duration.ofMinutes(15)), now.minusSeconds(i),
								Delivery.NO_SENDER, now.plus(Duration.ofMinutes(15))));
					}
				}
			});

			// 55 unread of each: the count is of the newest 50, the ones the box lists
			assertThat(unread(approver.username())).containsExactly(50, 50);

			// e-mail is read only by opening it: opening every one the mailbox lists brings the count to 0
			List<String> listed = JsonPath.read(body(demo.as(approver.username(), mvc.get().uri("/api/inbox/email"))),
					"$[*].id");
			assertThat(listed).hasSize(50);
			for (String id : listed) {
				assertThat(demo.as(approver.username(), mvc.post().uri("/api/inbox/email/{id}/read", id))).hasStatus(204);
			}
			assertThat(unread(approver.username())).containsExactly(0, 50);
			// the five older e-mails are unread still, and are not counted, as no box shows them
			assertThat(messages.inbox(approver.uuid(), Channel.EMAIL.name(), 55)).hasSize(55)
				.filteredOn(message -> message.readAt() == null)
				.extracting(Message::requestTitle)
				.containsExactlyInAnyOrder("Talep 50", "Talep 51", "Talep 52", "Talep 53", "Talep 54");
		}
		finally {
			closeUser(approver);
		}
	}

	@Test
	void unreadCountsTheMessagesAndReadingOneEmailLowersTheCount() {
		// a new approver, whose boxes are empty: a demo one may hold 50 unread e-mails from other tests, and the
		// count stops at 50
		Added approver = addUser("APPROVER", 4, "Okunmamış Onaycı");
		try {
			String user = approver.username();
			assertThat(unread(user)).containsExactly(0, 0);
			String id = announce(4);
			Map<String, Object> email = awaitMessage(user, "email", "", id);
			Map<String, Object> sms = awaitMessage(user, "sms", "", id);

			// the request left one e-mail and one text
			assertThat(unread(user)).containsExactly(1, 1);

			assertThat(demo.as(user, mvc.post().uri("/api/inbox/email/{id}/read", email.get("id")))).hasStatus(204);

			assertThat(unread(user)).containsExactly(0, 1);
			assertThat(awaitMessage(user, "email", "", id).get("read")).isEqualTo(true);
			// the text is not read by reading the e-mail
			assertThat(awaitMessage(user, "sms", "", id).get("read")).isEqualTo(false);
			// reading it again changes nothing, and is no error
			assertThat(demo.as(user, mvc.post().uri("/api/inbox/email/{id}/read", email.get("id")))).hasStatus(204);
			assertThat(unread(user)).containsExactly(0, 1);

			// opening the phone reads all of its texts
			assertThat(demo.as(user, mvc.post().uri("/api/inbox/sms/read"))).hasStatus(204);

			assertThat(unread(user)).containsExactly(0, 0);
			assertThat(awaitMessage(user, "sms", "", id).get("read")).isEqualTo(true);
			assertThat(sms.get("id")).isEqualTo(awaitMessage(user, "sms", "", id).get("id"));
		}
		finally {
			closeUser(approver);
		}
	}

	@Test
	void readingTheTextsOfOnePersonLeavesTheTextsAndTheEmailOfAnotherAlone() {
		String id = announce(4);
		awaitMessage("approver4", "sms", "", id);
		awaitMessage("approver5", "sms", "", id);
		awaitMessage("approver5", "email", "", id);
		int[] approver5 = unread("approver5");

		assertThat(demo.as("approver4", mvc.post().uri("/api/inbox/sms/read"))).hasStatus(204);

		assertThat(unread("approver5")).containsExactly(approver5);
		assertThat(awaitMessage("approver5", "sms", "", id).get("read")).isEqualTo(false);
	}

	// Whose messages

	@Test
	void anotherApproversMessageAnUnknownOneAndATextAreNotFoundAsAnEmail() {
		String id = announce(4);
		Map<String, Object> theirs = awaitMessage("approver5", "email", "", id);
		Map<String, Object> mine = awaitMessage("approver4", "sms", "", id);
		int[] approver5 = unread("approver5");

		// approver5's e-mail is not approver4's to read: it is answered like one that does not exist
		assertThat(demo.as("approver4", mvc.post().uri("/api/inbox/email/{id}/read", theirs.get("id"))))
			.hasStatus(HttpStatus.NOT_FOUND);
		assertThat(demo.as("approver4", mvc.post().uri("/api/inbox/email/{id}/read", UUID.randomUUID())))
			.hasStatus(HttpStatus.NOT_FOUND);
		// and one's own text is no e-mail
		assertThat(demo.as("approver4", mvc.post().uri("/api/inbox/email/{id}/read", mine.get("id"))))
			.hasStatus(HttpStatus.NOT_FOUND);

		assertThat(unread("approver5")).containsExactly(approver5);
		assertThat(awaitMessage("approver5", "email", "", id).get("read")).isEqualTo(false);
		assertThat(awaitMessage("approver4", "sms", "", id).get("read")).isEqualTo(false);
		// nobody reads another's box: the lists hold each one's own
		assertThat(find("approver4", "email", "", id).orElseThrow().get("id")).isNotEqualTo(theirs.get("id"));
		assertThat(find("approver4", "email", "", id).orElseThrow().get("to")).isEqualTo("Mert Kaya <approver4@example.com>");
		assertThat(theirs.get("to")).isEqualTo("Elif Demir <approver5@example.com>");
	}

	@Test
	void anAdminHasABoxToo() {
		Added second = addUser("ADMIN", null, "Ikinci Yönetici");
		try {
			String id = announce(3);
			bypass(id);

			// the other admin is told of the bypass by e-mail and by text, and the admin who made it is not; the one
			// just added has one other message in each box, the alert of their own addition
			Map<String, Object> email = awaitStarting(second.username(), "email", "?lang=tr", "Bypass ile onaylandı: ");
			Map<String, Object> sms = awaitStarting(second.username(), "sms", "?lang=tr", "Bypass ile onaylandı: ");
			awaitStarting(second.username(), "email", "?lang=tr", "Kullanıcı eklendi: Ikinci Yönetici");
			awaitStarting(second.username(), "sms", "?lang=tr", "Kullanıcı eklendi: Ikinci Yönetici");

			assertThat(email.get("subject")).isEqualTo("Bypass ile onaylandı: Bakım duyurusu");
			assertThat(email.get("to")).isEqualTo("Ikinci Yönetici <" + second.email() + ">");
			assertThat(email.get("link")).isEqualTo("/admin/audit");
			assertThat(sms.get("to")).isEqualTo(PHONE);
			assertThat(text(sms)).startsWith("Bypass ile onaylandı: Bakım duyurusu. ");
			assertThat(starting("admin", "email", "", "Approved by bypass: ")).isEmpty();
			assertThat(starting("admin", "sms", "", "Approved by bypass: ")).isEmpty();
			// the admin's own counts, and reading, work as an approver's do. Other tests close users, which sends every
			// admin an alert of its own at any moment, so the counts are only held to include this test's two messages
			// and reading is checked on the message itself
			int[] counts = unread(second.username());
			assertThat(counts[0]).isGreaterThanOrEqualTo(2);
			assertThat(counts[1]).isGreaterThanOrEqualTo(2);
			assertThat(email.get("read")).isEqualTo(false);
			assertThat(demo.as(second.username(), mvc.post().uri("/api/inbox/email/{id}/read", email.get("id"))))
				.hasStatus(204);
			assertThat(awaitStarting(second.username(), "email", "?lang=tr", "Bypass ile onaylandı: ").get("read"))
				.isEqualTo(true);
			assertThat(awaitStarting(second.username(), "email", "?lang=tr", "Kullanıcı eklendi: Ikinci Yönetici")
				.get("read")).isEqualTo(false);
			assertThat(unread(second.username())[0]).isGreaterThanOrEqualTo(1);
		}
		finally {
			closeUser(second);
		}
	}

	@Test
	void anAdminsChangeThatTakesTheirCodeIsInTheOtherAdminsBoxes() {
		Added second = addUser("ADMIN", null, "Üçüncü Yönetici");
		String name = "Uyarı Onaycı " + UUID.randomUUID().toString().substring(0, 8);
		Added approver = addUser("APPROVER", 3, name);
		try {
			// adding an approver takes the admin's code: the other admin reads of it, as of a bypass
			Map<String, Object> email = awaitStarting(second.username(), "email", "?lang=tr", "Kullanıcı eklendi: " + name);
			Map<String, Object> sms = awaitStarting(second.username(), "sms", "", "User added: " + name);

			assertThat(email.get("subject")).isEqualTo("Kullanıcı eklendi: " + name);
			assertThat(email.get("to")).isEqualTo("Üçüncü Yönetici <" + second.email() + ">");
			assertThat(email.get("link")).isEqualTo("/admin/audit");
			assertThat(text(email))
				.contains("\nİşlem: Kullanıcı eklendi\nKullanıcı: " + name + "\nYönetici: Umut Aydın\n");
			assertThat(sms.get("to")).isEqualTo(PHONE);
			assertThat(sms.get("link")).isEqualTo("/admin/audit");
			assertThat(text(sms)).isEqualTo("User added: " + name + ". Admin: Umut Aydın. http://localhost:4200/admin/audit");
			// the admin who made it is not told
			assertThat(starting("admin", "email", "", "User added: " + name)).isEmpty();
			assertThat(starting("admin", "sms", "", "User added: " + name)).isEmpty();
		}
		finally {
			closeUser(approver);
			closeUser(second);
		}
	}

	// Who may, and what is asked for

	@Test
	void aTraderOrARequesterIsRefusedEveryEndpoint() {
		for (String user : List.of("trader", "requester")) {
			assertThat(demo.as(user, mvc.get().uri("/api/inbox/email"))).as(user).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(demo.as(user, mvc.get().uri("/api/inbox/sms"))).as(user).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(demo.as(user, mvc.get().uri("/api/inbox/unread"))).as(user).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(demo.as(user, mvc.post().uri("/api/inbox/email/{id}/read", UUID.randomUUID()))).as(user)
				.hasStatus(HttpStatus.FORBIDDEN);
			assertThat(demo.as(user, mvc.post().uri("/api/inbox/sms/read"))).as(user).hasStatus(HttpStatus.FORBIDDEN);
		}
	}

	@Test
	void everyEndpointNeedsALogin() {
		assertThat(mvc.get().uri("/api/inbox/email")).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(mvc.get().uri("/api/inbox/sms")).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(mvc.get().uri("/api/inbox/unread")).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(mvc.post().uri("/api/inbox/email/{id}/read", UUID.randomUUID())).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(mvc.post().uri("/api/inbox/sms/read")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void anInvalidZoneAnInvalidLanguageAndAnUnknownBoxAreRefused() {
		assertThat(demo.as("approver4", mvc.get().uri("/api/inbox/email?zone=Mars/Base"))).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(demo.as("approver4", mvc.get().uri("/api/inbox/sms?zone=%2B25:00"))).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(demo.as("approver4", mvc.get().uri("/api/inbox/email?lang=fr"))).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(demo.as("approver4", mvc.get().uri("/api/inbox/fax"))).hasStatus(HttpStatus.NOT_FOUND);
		// a zone that is empty is none given
		assertThat(demo.as("approver4", mvc.get().uri("/api/inbox/email?zone="))).hasStatusOk();
		assertThat(demo.as("approver4", mvc.get().uri("/api/inbox/email?lang=tr&zone=America/New_York"))).hasStatusOk();
	}

	// What drives the flows

	/** Puts an announcement for the demo requester behind the gate at {@code level}, as the demo system. */
	private String announce(int level) {
		String request = "{\"id\":\"inbox-" + UUID.randomUUID() + "\",\"level\":" + level
				+ ",\"requestedBy\":\"requester\",\"title\":\"Bakım duyurusu\"}";
		MvcTestResult sent = mvc.post().uri("/api/requests")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + ANNOUNCEMENTS_KEY)
			.contentType(MediaType.APPLICATION_JSON)
			.content(request)
			.exchange();
		assertThat(sent).hasStatus2xxSuccessful();
		return read(sent, "$.requestId");
	}

	private Instant deadlineOf(String requestId) {
		return Instant.parse(read(demo.as("admin", mvc.get().uri("/api/approvals/{id}", requestId)), "$.deadline"));
	}

	private void bypass(String requestId) {
		String code = DemoCodes.current(demo, "admin");
		assertThat(demo.as("admin", mvc.post().uri("/api/approvals/{id}/bypass", requestId)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"reason\":\"Bakım penceresi\",\"code\":\"" + code + "\"}"))).hasStatus(204);
	}

	/** A user an admin added: their id and username, which their e-mail address is made of. */
	record Added(String id, String username) {

		UUID uuid() {
			return UUID.fromString(id);
		}

		String email() {
			return username + "@example.com";
		}
	}

	/** Adds a user who logs in at once, as the demo data has it. The caller closes them: the database is shared. */
	private Added addUser(String role, Integer level, String displayName) {
		String username = "inbox-" + UUID.randomUUID().toString().substring(0, 8);
		MvcTestResult added = demo.withCode("admin", mvc.post().uri("/api/admin/users")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"displayName\":\"" + displayName + "\",\"username\":\"" + username + "\",\"email\":\"" + username
					+ "@example.com\",\"phoneNumber\":\"" + PHONE + "\",\"role\":\"" + role + "\",\"approvalLevel\":"
					+ level + "}"));
		assertThat(added).hasStatus(201);
		return new Added(read(added, "$.user.id"), username);
	}

	private void closeUser(Added user) {
		assertThat(demo.as("admin", mvc.post().uri("/api/admin/users/{id}/close", user.id()))).hasStatus(204);
	}

	// What reads the boxes

	/** The message about the request in the box, once the planner has written it. */
	private Map<String, Object> awaitMessage(String user, String box, String query, String requestId) {
		await().atMost(Duration.ofSeconds(10)).until(() -> find(user, box, query, requestId).isPresent());
		return find(user, box, query, requestId).orElseThrow();
	}

	private Optional<Map<String, Object>> find(String user, String box, String query, String requestId) {
		return withLink(user, box, query, "/approvals/" + requestId).stream().findFirst();
	}

	/** The newest message in the box whose subject, or whose text for an SMS, starts so, once there is one. */
	private Map<String, Object> awaitStarting(String user, String box, String query, String start) {
		await().atMost(Duration.ofSeconds(10)).until(() -> !starting(user, box, query, start).isEmpty());
		return starting(user, box, query, start).get(0);
	}

	private List<Map<String, Object>> starting(String user, String box, String query, String start) {
		return list(user, box, query).stream()
			.filter(message -> ((String) (box.equals("sms") ? message.get("text") : message.get("subject")))
				.startsWith(start))
			.toList();
	}

	private List<Map<String, Object>> withLink(String user, String box, String query, String link) {
		return list(user, box, query).stream().filter(message -> link.equals(message.get("link"))).toList();
	}

	private List<Map<String, Object>> list(String user, String box, String query) {
		MvcTestResult answer = demo.as(user, mvc.get().uri("/api/inbox/" + box + query));
		assertThat(answer).hasStatusOk();
		return JsonPath.read(body(answer), "$");
	}

	/** How many e-mails and how many texts the person has not read. */
	private int[] unread(String user) {
		MvcTestResult counts = demo.as(user, mvc.get().uri("/api/inbox/unread"));
		assertThat(counts).hasStatusOk();
		String body = body(counts);
		assertThat(JsonPath.<Map<String, Object>>read(body, "$")).containsOnlyKeys("email", "sms");
		return new int[] { JsonPath.read(body, "$.email"), JsonPath.read(body, "$.sms") };
	}

	private static String text(Map<String, Object> message) {
		return (String) message.get("text");
	}

	/** The body as UTF-8: a JSON answer says no charset, and the titles are Turkish. */
	private static String body(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
		}
		catch (UnsupportedEncodingException e) {
			throw new IllegalStateException(e);
		}
	}
}

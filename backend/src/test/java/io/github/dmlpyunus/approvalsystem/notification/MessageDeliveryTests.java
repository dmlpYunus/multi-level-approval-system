package io.github.dmlpyunus.approvalsystem.notification;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration.KAFKA;
import static io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration.POSTGRES;
import static io.github.dmlpyunus.approvalsystem.integration.DemoSystems.ANNOUNCEMENTS_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import io.github.dmlpyunus.approvalsystem.DemoCodes;
import io.github.dmlpyunus.approvalsystem.DemoLogin;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalStatus;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import jakarta.mail.Message.RecipientType;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * The messages that wait are sent, by the delivery as it runs on its own, every 200 ms here, and in Turkish. E-mails go
 * to a mail sender that keeps them, texts to an SMS sender of the test's own, which takes the place of the webhook
 * that is set up too. Messages are planned from real flows: an announcement, and a decision.
 * <p>
 * This context, and its delivery, outlives the test, and would send, and so mark, the messages that other tests expect
 * to find waiting on the database they share. It runs on a database of its own, made and migrated for it, with the demo
 * data. Each test works on a request of its own, and the fake senders are told what to do by its title, which the
 * texts carry. Where a test needs a message to be due before its time, it moves the time in the table, for the rows of
 * its own request, rather than the clock of the application.
 */
@SpringBootTest(properties = { "app.notifications.delivery.enabled=true", "app.notifications.delivery.interval=200ms",
		"app.notifications.mail.host=fake", "app.notifications.mail.from=" + MessageDeliveryTests.FROM,
		"NOTIFICATION_LANGUAGE=tr" })
@AutoConfigureMockMvc
@Import(MessageDeliveryTests.Senders.class)
class MessageDeliveryTests {

	static final String FROM = "Onay Sistemi <onay@example.com>";

	static final String REFUSAL = "The test server refused the message";

	static final Duration PATIENCE = Duration.ofSeconds(10);

	static final String DATABASE = newDatabase();

	/** Where the SMS webhook points: a port nothing listens on, so that a text sent there is not sent. */
	static final int NOWHERE = closedPort();

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", () -> urlOf(DATABASE));
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
		registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
		registry.add("app.notifications.sms.webhook-url", () -> "http://127.0.0.1:" + NOWHERE + "/sms");
	}

	@Autowired MockMvcTester mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired ApprovalService approvals;
	@Autowired ApplicationContext context;
	@Autowired MessageRepository messages;
	@Autowired TransactionTemplate transactions;
	@Autowired Mailbox mailbox;
	@Autowired Phone phone;

	DemoLogin demo;

	@BeforeEach
	void setUp() {
		demo = new DemoLogin(mvc);
	}

	/** A message as the table keeps it, with where it is on its way. */
	record Row(UUID id, String kind, String channel, UUID recipientId, String address, String delivery, int attempts,
			Instant nextAttemptAt, Instant giveUpAt, Instant sentAt, String lastError) {
	}

	@Test
	void aWaitingEmailIsSentOnceInTheInstallationsLanguage() throws Exception {
		String title = title("Bakım duyurusu");
		Instant before = Instant.now();

		// level 3: an e-mail for approver3 and each approver above
		RequestId id = announce(3, "requester", title);

		List<Row> rows = awaitRows(id, row -> row.delivery().equals("SENT"));
		assertThat(rows).extracting(Row::recipientId)
			.contains(DemoUsers.APPROVER_LEVEL_3, DemoUsers.APPROVER_LEVEL_4, DemoUsers.APPROVER_LEVEL_5);
		assertThat(rows).allSatisfy(row -> {
			assertThat(row.channel()).isEqualTo("EMAIL");
			assertThat(row.attempts()).isOne();
			assertThat(row.sentAt()).isBetween(before, Instant.now());
			assertThat(row.nextAttemptAt()).isNull();
			assertThat(row.lastError()).isNull();
		});

		// one e-mail each, in Turkish, from the installation's address to the approver by name
		assertThat(mailbox.delivered(title)).hasSameSizeAs(rows);
		MimeMessage mail = mailbox.delivered(title, "approver3@example.com");
		InternetAddress to = (InternetAddress) mail.getRecipients(RecipientType.TO)[0];
		assertThat(to.getPersonal()).isEqualTo("Zeynep Çelik");
		assertThat(mail.getFrom()).containsExactly(new InternetAddress(FROM));
		assertThat(mail.getSubject()).isEqualTo("Onayınızı bekleyen talep: " + title);
		assertThat((String) mail.getContent())
			.startsWith("Sayın Zeynep Çelik,\n\nOnayınızı bekleyen yeni bir talep var.")
			.contains("\nTalep: " + title + "\n")
			.contains("\nTalebi açın: http://localhost:4200/approvals/" + id.value() + "\n")
			.endsWith("Bu iletiyi yanıtlamayın.");

		// and never again, though the delivery runs every 200 ms
		await().during(Duration.ofSeconds(1)).atMost(PATIENCE)
			.untilAsserted(() -> assertThat(mailbox.tried(title)).hasSameSizeAs(rows));
	}

	@Test
	void aFailedMessageIsTriedAgainAndASentOneNever() {
		String title = title("Yeniden deneme");
		mailbox.refuse(title);
		Instant before = Instant.now();

		RequestId id = announce(3, "requester", title);

		// each e-mail is tried, refused, and waits 30 seconds for the next try
		List<Row> refused = awaitRows(id, row -> row.lastError() != null);
		Instant after = Instant.now();
		assertThat(refused).allSatisfy(row -> {
			assertThat(row.delivery()).isEqualTo("WAITING");
			assertThat(row.attempts()).isOne();
			assertThat(row.lastError()).isEqualTo(MailSendException.class.getName() + ": " + REFUSAL);
			assertThat(row.nextAttemptAt()).isBetween(before.plusSeconds(30), after.plusSeconds(30));
			assertThat(row.sentAt()).isNull();
		});
		await().during(Duration.ofSeconds(1)).atMost(PATIENCE)
			.untilAsserted(() -> assertThat(mailbox.tried(title)).hasSameSizeAs(refused));

		// the server takes them now, and the next try is due
		mailbox.accept(title);
		dueNow(id);

		List<Row> sent = awaitRows(id, row -> row.delivery().equals("SENT"));
		assertThat(sent).allSatisfy(row -> {
			assertThat(row.attempts()).isEqualTo(2);
			assertThat(row.sentAt()).isAfter(after);
			assertThat(row.nextAttemptAt()).isNull();
		});
		assertThat(mailbox.delivered(title)).hasSameSizeAs(sent);

		// a sent message is not sent again, not even when its time in the table says it is due
		dueNow(id);
		await().during(Duration.ofSeconds(1)).atMost(PATIENCE).untilAsserted(() -> {
			assertThat(mailbox.tried(title)).hasSize(sent.size() * 2);
			assertThat(rows(id)).extracting(Row::delivery).containsOnly("SENT");
		});
	}

	@Test
	void aMessageIsTriedUntilItIsOfNoUse() {
		String title = title("Son deneme");
		mailbox.refuse(title);

		RequestId id = announce(3, "requester", title);
		List<Row> refused = awaitRows(id, row -> row.lastError() != null);

		// the next try is due, and the one after it, a minute later, would come after the time it is of use for: it is
		// the last one
		Instant now = Instant.now();
		jdbc.update("UPDATE notification_message SET give_up_at = ?, next_attempt_at = ? WHERE request_id = ?",
				OffsetDateTime.ofInstant(now.plusSeconds(30), ZoneOffset.UTC),
				OffsetDateTime.ofInstant(now.minusSeconds(1), ZoneOffset.UTC), id.value());

		List<Row> failed = awaitRows(id, row -> row.delivery().equals("FAILED"));
		assertThat(failed).hasSameSizeAs(refused).allSatisfy(row -> {
			assertThat(row.attempts()).isEqualTo(2);
			// the exception's class and the first line of its message
			assertThat(row.lastError()).isEqualTo(MailSendException.class.getName() + ": " + REFUSAL);
			assertThat(row.nextAttemptAt()).isNull();
			assertThat(row.sentAt()).isNull();
		});

		// and it is not tried again, not even when its time in the table says it is due
		mailbox.accept(title);
		dueNow(id);
		await().during(Duration.ofSeconds(1)).atMost(PATIENCE).untilAsserted(() -> {
			assertThat(mailbox.tried(title)).hasSize(refused.size() * 2);
			assertThat(mailbox.delivered(title)).isEmpty();
			assertThat(rows(id)).extracting(Row::delivery).containsOnly("FAILED");
		});
	}

	@Test
	void theWaitBeforeAnotherTryDoublesFromThirtySecondsToTenMinutes() {
		assertThat(MessageDelivery.waitAfter(1)).isEqualTo(Duration.ofSeconds(30));
		assertThat(MessageDelivery.waitAfter(2)).isEqualTo(Duration.ofMinutes(1));
		assertThat(MessageDelivery.waitAfter(3)).isEqualTo(Duration.ofMinutes(2));
		assertThat(MessageDelivery.waitAfter(5)).isEqualTo(Duration.ofMinutes(8));
		assertThat(MessageDelivery.waitAfter(6)).isEqualTo(Duration.ofMinutes(10));
		assertThat(MessageDelivery.waitAfter(1_000)).isEqualTo(Duration.ofMinutes(10));
	}

	@Test
	void aFailingSmsHoldsUpNeitherTheEmailNorTheDecision() throws Exception {
		String title = title("Askıda kalan");
		CountDownLatch release = new CountDownLatch(1);
		phone.hold(title, release);
		RequestId held;
		try {
			// level 4: an e-mail and a text for approver4, approver5, approver5b and approver5c
			held = announce(4, "requester", title);

			// a text is in the hands of an SMS sender that does not answer
			await().atMost(PATIENCE).until(() -> phone.holding(title));
			// whose it is: they are the one who decides below, so that the text behind it asks someone still asked
			String heldFor = Map.of("+905550000014", "approver4", "+905550000015", "approver5",
					"+905550000016", "approver5b", "+905550000017", "approver5c").get(phone.tried(title).getFirst().to());

			// a request that comes now is mailed meanwhile: its e-mails are due only after the text was held
			String later = title("Sonra gelen");
			RequestId next = announce(3, "requester", later);
			List<Row> mailed = awaitRows(next, row -> row.delivery().equals("SENT"));
			assertThat(mailbox.delivered(later)).hasSameSizeAs(mailed);
			// and so are the e-mails beside the held text, while the texts wait
			assertThat(awaitRows(held, "EMAIL", row -> row.delivery().equals("SENT"))).extracting(Row::recipientId)
				.contains(DemoUsers.APPROVER_LEVEL_4, DemoUsers.APPROVER_LEVEL_5, DemoUsers.APPROVER_LEVEL_5_B,
						DemoUsers.APPROVER_LEVEL_5_C);
			assertThat(rows(held, "SMS")).isNotEmpty().extracting(Row::delivery).containsOnly("WAITING");

			// an approver decides through the API, with the code the level asks for
			MvcTestResult approved = demo.as(heldFor, mvc.post().uri("/api/approvals/{id}/approve", held.value())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"code\":\"" + code(heldFor) + "\"}"));
			assertThat(approved).hasStatus(204);

			// all while the sender still holds the text
			assertThat(phone.holding(title)).isTrue();
			assertThat(release.getCount()).isOne();
		}
		finally {
			release.countDown();
		}

		// let go, the held text goes out, and the one after it
		List<Row> texts = awaitRows(held, "SMS", row -> row.delivery().equals("SENT"));
		assertThat(phone.delivered(title)).hasSameSizeAs(texts);
	}

	@Test
	void aMessageAboutASettledRequestIsDropped() {
		String title = title("Karara bağlanan");
		mailbox.refuse(title);

		// level 1: one approval, from any approver
		RequestId id = announce(1, "requester", title);
		List<Row> refused = awaitRows(id, row -> row.lastError() != null);

		// the request is decided while its e-mails wait for the next try
		approvals.approve(id, new UserId(DemoUsers.APPROVER_LEVEL_2));
		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.APPROVED);
		mailbox.accept(title);
		dueNow(id);

		// what asked for a decision that is made is not sent
		List<Row> dropped = awaitRows(id, row -> row.delivery().equals("DROPPED"));
		assertThat(dropped).hasSameSizeAs(refused).allSatisfy(row -> {
			assertThat(row.kind()).isEqualTo("NEW_REQUEST");
			assertThat(row.nextAttemptAt()).isNull();
			assertThat(row.sentAt()).isNull();
		});
		await().during(Duration.ofSeconds(1)).atMost(PATIENCE).untilAsserted(() -> {
			assertThat(mailbox.tried(title)).hasSameSizeAs(refused);
			assertThat(mailbox.delivered(title)).isEmpty();
		});
	}

	@Test
	void aNewRequestMessageIsDroppedAfterTheDeadline() {
		String holding = title("Bekleten");
		String title = title("Süresi geçen");
		CountDownLatch release = new CountDownLatch(1);
		phone.hold(holding, release);
		RequestId id;
		try {
			// a text in the hands of an SMS sender that does not answer holds up the texts behind it
			announce(4, "requester", holding);
			await().atMost(PATIENCE).until(() -> phone.holding(holding));

			// level 4: an e-mail and a text for approver4 and the three approvers at level 5; the texts wait behind the held
			// one
			id = announce(4, "requester", title);
			awaitRows(id, "SMS", row -> row.delivery().equals("WAITING"));
			// meanwhile the deadline passes, before the expiry runs: the request is still pending
			deadlinePassed(id);
		}
		finally {
			release.countDown();
		}

		// what asked for a decision that can no longer be made is not sent, at its first try
		List<Row> dropped = awaitRows(id, "SMS", row -> row.delivery().equals("DROPPED"));
		assertThat(dropped).allSatisfy(row -> {
			assertThat(row.kind()).isEqualTo("NEW_REQUEST");
			assertThat(row.attempts()).isOne();
			assertThat(row.nextAttemptAt()).isNull();
		});
		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
		await().during(Duration.ofSeconds(1)).atMost(PATIENCE)
			.untilAsserted(() -> assertThat(phone.tried(title)).isEmpty());
	}

	@Test
	void aReminderMessageIsDroppedAfterTheDeadline() {
		String title = title("Geç hatırlatma");

		// level 3: an e-mail for approver3 and each approver above
		RequestId id = announce(3, "requester", title);
		List<Row> asked = awaitRows(id, row -> row.delivery().equals("SENT"));
		// the deadline passes, before the expiry runs: the request is still pending
		Instant deadline = deadlinePassed(id);
		// and a reminder that was planned before it comes to its first try only now
		transactions.executeWithoutResult(status -> messages.addIfNew(reminder(id, DemoUsers.APPROVER_LEVEL_4,
				"Mert Kaya", "approver4@example.com", title, deadline, deadline.minus(Duration.ofMinutes(3)))));

		List<Row> rows = awaitRows(id, row -> row.delivery().equals(row.kind().equals("NEW_REQUEST") ? "SENT" : "DROPPED"));
		assertThat(rows).filteredOn(row -> row.kind().equals("FIRST_REMINDER")).singleElement().satisfies(row -> {
			assertThat(row.attempts()).isOne();
			assertThat(row.nextAttemptAt()).isNull();
		});
		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
		await().during(Duration.ofSeconds(1)).atMost(PATIENCE)
			.untilAsserted(() -> assertThat(mailbox.tried(title)).hasSameSizeAs(asked));
	}

	@Test
	void aMessageAboutARequestThatIsNotThereIsDropped() {
		// no flow makes one: a message is planned from an event of a request that is stored
		RequestId nowhere = RequestId.random();
		Instant now = Instant.now();
		String title = title("Kayıp");
		transactions.executeWithoutResult(status -> messages.addIfNew(new Message(nowhere.value() + "/NEW_REQUEST",
				MessageKind.NEW_REQUEST, Channel.EMAIL, DemoUsers.APPROVER_LEVEL_4, "Mert Kaya", "approver4@example.com",
				nowhere.value(), "announcement", title, now.plus(Duration.ofMinutes(30)), now, Delivery.WAITING,
				now.plus(Duration.ofMinutes(30)))));

		assertThat(awaitRows(nowhere, row -> row.delivery().equals("DROPPED"))).singleElement()
			.satisfies(row -> assertThat(row.nextAttemptAt()).isNull());
		assertThat(mailbox.tried(title)).isEmpty();
	}

	@Test
	void anAlertAboutASettledRequestIsSentAllTheSame() {
		String title = title("Onaycısız");
		mailbox.refuse(title);

		// approver5 asks at level 5, where nobody else may approve, the other two at level 5 being away: the admins
		// hear that only they can decide
		awayFromLevelFive();
		try {
			RequestId id = announce(5, "approver5", title);
			List<Row> refused = awaitRows(id, row -> row.lastError() != null);
			assertThat(refused).extracting(Row::kind).containsOnly("NO_APPROVER");

			// an admin decides, while the alert waits for the next try
			approvals.rejectAsAdmin(id, new UserId(DemoUsers.ADMIN), "Kapsam dışı");
			assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.REJECTED);
			mailbox.accept(title);
			dueNow(id);

			// an alert is news of the request, decided or not
			List<Row> sent = awaitRows(id, row -> row.delivery().equals("SENT"));
			assertThat(sent).hasSameSizeAs(refused);
			assertThat(mailbox.delivered(title)).extracting(MessageDeliveryTests::subjectOf)
				.containsOnly("Yetkili onaycı yok: " + title);
		}
		finally {
			backAtLevelFive();
		}
	}

	@Test
	void theAlertOfAnAdminsChangeIsSentThoughItIsAboutNoRequest() throws Exception {
		Added second = addUser("ADMIN", null, "Uyarılan Yönetici");
		// the admin adds an approver, which takes their code: the other admin is told, by e-mail and by SMS
		String name = title("Uyarı Onaycı");
		Added approver = addUser("APPROVER", 3, name);
		try {
			List<Row> sent = awaitAlerts(name, row -> row.delivery().equals("SENT"));

			assertThat(sent).extracting(Row::recipientId).containsOnly(second.uuid());
			assertThat(sent).extracting(Row::channel).containsExactlyInAnyOrder("EMAIL", "SMS");
			MimeMessage mail = mailbox.delivered(name, second.email());
			assertThat(mail.getSubject()).isEqualTo("Kullanıcı eklendi: " + name);
			assertThat((String) mail.getContent())
				.startsWith("Sayın Uyarılan Yönetici,\n\nBir yönetici, tek kullanımlık kod isteyen bir işlem yaptı.\n\n")
				.contains("\nİşlem: Kullanıcı eklendi\nKullanıcı: " + name + "\nYönetici: Umut Aydın\n")
				.contains("\nDenetim kaydını açın: http://localhost:4200/admin/audit\n");
			assertThat(phone.delivered(name)).singleElement().satisfies(text -> {
				assertThat(text.to()).isEqualTo("+905550000123");
				assertThat(text.text())
					.isEqualTo("Kullanıcı eklendi: " + name + ". Yönetici: Umut Aydın. http://localhost:4200/admin/audit");
			});
		}
		finally {
			closeUser(approver);
			closeUser(second);
		}
	}

	/** Takes approver5b and approver5c out of the roster, so that approver5 is the only one who could decide at 5. */
	private void awayFromLevelFive() {
		jdbc.update("UPDATE app_user SET active = FALSE WHERE username IN ('approver5b', 'approver5c')");
	}

	private void backAtLevelFive() {
		jdbc.update("UPDATE app_user SET active = TRUE WHERE username IN ('approver5b', 'approver5c')");
	}

	@Test
	void aNewRequestOrAReminderToAnApproverWhoHasDecidedIsDropped() {
		String title = title("Kararını veren");
		mailbox.refuse(title);

		// level 3: two approvals, from any of approver3, approver4 and the three approvers at level 5
		RequestId id = announce(3, "requester", title);
		List<Row> refused = awaitRows(id, row -> row.lastError() != null);
		assertThat(refused).extracting(Row::recipientId)
			.contains(DemoUsers.APPROVER_LEVEL_3, DemoUsers.APPROVER_LEVEL_4, DemoUsers.APPROVER_LEVEL_5);

		// approver3 approves while the e-mails wait for the next try: the request waits for one approval more
		approvals.approve(id, new UserId(DemoUsers.APPROVER_LEVEL_3));
		assertThat(approvals.statusOf(id)).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
		mailbox.accept(title);
		// and a reminder comes for approver3 and for approver4
		Instant deadline = approvals.view(id).deadline();
		Instant now = Instant.now();
		transactions.executeWithoutResult(status -> {
			messages.addIfNew(reminder(id, DemoUsers.APPROVER_LEVEL_3, "Zeynep Çelik", "approver3@example.com", title,
					deadline, now));
			messages.addIfNew(reminder(id, DemoUsers.APPROVER_LEVEL_4, "Mert Kaya", "approver4@example.com", title,
					deadline, now));
		});
		dueNow(id);

		// approver3 is asked for nothing more, and the others are, as the request waits for them
		List<Row> done = awaitRows(id,
				row -> row.delivery().equals(row.recipientId().equals(DemoUsers.APPROVER_LEVEL_3) ? "DROPPED" : "SENT"));
		assertThat(done).filteredOn(row -> row.recipientId().equals(DemoUsers.APPROVER_LEVEL_3))
			.extracting(Row::kind)
			.containsExactlyInAnyOrder("NEW_REQUEST", "FIRST_REMINDER");
		assertThat(done).filteredOn(row -> row.recipientId().equals(DemoUsers.APPROVER_LEVEL_4))
			.extracting(Row::kind)
			.containsExactlyInAnyOrder("NEW_REQUEST", "FIRST_REMINDER");
		await().during(Duration.ofSeconds(1)).atMost(PATIENCE).untilAsserted(() ->
				assertThat(mailbox.delivered(title)).extracting(MessageDeliveryTests::addressOf)
					.doesNotContain("approver3@example.com")
					.contains("approver4@example.com", "approver5@example.com"));
	}

	@Test
	void aNewRequestToAnApproverWhoseAccountWasClosedIsDropped() throws Exception {
		String title = title("Kapanan onaycı");
		mailbox.refuse(title);
		Added approver = addUser("APPROVER", 3, "Kapanan Onaycı");
		try {
			RequestId id = announce(3, "requester", title);
			List<Row> refused = awaitRows(id, row -> row.lastError() != null);
			assertThat(refused).extracting(Row::recipientId).contains(approver.uuid(), DemoUsers.APPROVER_LEVEL_3);

			// the account is closed while the e-mails wait for the next try
			closeUser(approver);
			mailbox.accept(title);
			dueNow(id);

			// a closed user is never told anything; the others are
			awaitRows(id, row -> row.delivery().equals(row.recipientId().equals(approver.uuid()) ? "DROPPED" : "SENT"));
			await().during(Duration.ofSeconds(1)).atMost(PATIENCE).untilAsserted(() ->
					assertThat(mailbox.delivered(title)).extracting(MessageDeliveryTests::addressOf)
						.doesNotContain(approver.email())
						.contains("approver3@example.com"));
		}
		finally {
			closeUser(approver);
		}
	}

	@Test
	void anAlertToAnAdminWhoseAccountWasClosedIsDropped() throws Exception {
		String title = title("Kapanan yönetici");
		mailbox.refuse(title);
		Added second = addUser("ADMIN", null, "Kapanan Yönetici");
		try {
			awayFromLevelFive();
			// approver5 asks at level 5, where nobody else may approve: every admin is told
			RequestId id = announce(5, "approver5", title);
			List<Row> refused = awaitRows(id, row -> row.lastError() != null);
			assertThat(refused).extracting(Row::recipientId).containsExactlyInAnyOrder(DemoUsers.ADMIN, second.uuid());

			// the second admin's account is closed while the alerts wait for the next try
			closeUser(second);
			mailbox.accept(title);
			dueNow(id);

			awaitRows(id, row -> row.delivery().equals(row.recipientId().equals(second.uuid()) ? "DROPPED" : "SENT"));
			await().during(Duration.ofSeconds(1)).atMost(PATIENCE).untilAsserted(() ->
					assertThat(mailbox.delivered(title)).extracting(MessageDeliveryTests::addressOf)
						.doesNotContain(second.email())
						.hasSize(1));
		}
		finally {
			backAtLevelFive();
			closeUser(second);
		}
	}

	@Test
	void anOwnSmsSenderTakesThePlaceOfTheWebhook() {
		// the webhook is set up, and the test's own sender, marked primary, is there beside it
		assertThat(context.getBeansOfType(SmsSender.class).values()).hasSize(2)
			.contains(phone)
			.hasAtLeastOneElementOfType(WebhookSmsSender.class);
		String title = title("Kendi gönderici");

		RequestId id = announce(4, "requester", title);

		// the texts go out, which they could not through the webhook, where nothing answers
		List<Row> texts = awaitRows(id, "SMS", row -> row.delivery().equals("SENT"));
		assertThat(texts).extracting(Row::recipientId).contains(DemoUsers.APPROVER_LEVEL_4, DemoUsers.APPROVER_LEVEL_5);
		assertThat(phone.delivered(title)).extracting(Phone.Text::to)
			.containsExactlyInAnyOrderElementsOf(texts.stream().map(Row::address).toList())
			.contains("+905550000014");
		// in Turkish, with the link
		assertThat(phone.delivered(title)).allSatisfy(text -> assertThat(text.text())
			.startsWith("Onayınızı bekleyen talep: " + title + ". ")
			.contains(", son tarih ")
			.endsWith(". http://localhost:4200/approvals/" + id.value()));
	}

	@Test
	@ExtendWith(OutputCaptureExtension.class)
	void aFailureIsAWarningWithTheMessageAndTheAttemptAndNotTheAddressOrTheText(CapturedOutput output) {
		String title = title("Günlük kaydı");
		mailbox.refuse(title);

		RequestId id = announce(3, "requester", title);
		List<Row> refused = awaitRows(id, row -> row.lastError() != null);

		for (Row row : refused) {
			await().atMost(PATIENCE).until(() -> output.getAll().lines().anyMatch(line -> line.contains(row.id().toString())));
			assertThat(output.getAll().lines().filter(line -> line.contains(row.id().toString())))
				.singleElement()
				.satisfies(line -> assertThat(line).contains("WARN", "EMAIL", "attempt 1", MailSendException.class.getName())
					.doesNotContain(row.address())
					.doesNotContain(title)
					.doesNotContain(REFUSAL));
		}
		// and nothing of the text in any line of the delivery: not its title, not a line of its body, not an address
		assertThat(output.getAll().lines().filter(line -> line.contains(MessageDelivery.class.getSimpleName())))
			.isNotEmpty()
			.noneMatch(line -> line.contains(title) || line.contains("Sayın ") || line.contains("@example.com"));
	}

	@Test
	void aMailServerThatIsDownLeavesTheHealthCheckUp() {
		// the installation's own sender is there, for a host that does not exist
		assertThat(context.getBeansOfType(JavaMailSenderImpl.class).values())
			.anySatisfy(sender -> assertThat(sender.getHost()).isEqualTo("fake"));

		assertThat(mvc.get().uri("/actuator/health").exchange()).hasStatusOk();
	}

	// What drives the flows

	/** A title of this test's own, which the fake senders know its messages by. */
	private static String title(String words) {
		return words + " " + UUID.randomUUID().toString().substring(0, 8);
	}

	/** Puts an announcement behind the gate at {@code level} for {@code requestedBy}, as the demo system. */
	private RequestId announce(int level, String requestedBy, String title) {
		String request = "{\"id\":\"delivery-" + UUID.randomUUID() + "\",\"level\":" + level + ",\"requestedBy\":\""
				+ requestedBy + "\",\"title\":\"" + title + "\"}";
		MvcTestResult sent = mvc.post().uri("/api/requests")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + ANNOUNCEMENTS_KEY)
			.contentType(MediaType.APPLICATION_JSON)
			.content(request)
			.exchange();
		assertThat(sent).hasStatus(201);
		return new RequestId(UUID.fromString(read(sent, "$.requestId")));
	}

	/** A first reminder by e-mail to {@code recipient}, as the planner writes one, due at once. */
	private static Message reminder(RequestId id, UUID recipient, String name, String address, String title,
			Instant deadline, Instant now) {
		return new Message(id.value() + "/FIRST_REMINDER", MessageKind.FIRST_REMINDER, Channel.EMAIL, recipient, name,
				address, id.value(), "announcement", title, deadline, now, Delivery.WAITING, deadline);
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

	/**
	 * Adds a user who logs in at once, as the demo data has it, with the code of the admin, which an approver or an
	 * admin asks for. The test closes them, so that no other test meets them.
	 */
	private Added addUser(String role, Integer level, String displayName) throws UnsupportedEncodingException {
		String username = "delivery-" + UUID.randomUUID().toString().substring(0, 8);
		MvcTestResult added = demo.as("admin", mvc.post().uri("/api/admin/users")
			.header(DemoCodes.HEADER, code("admin"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"displayName\":\"" + displayName + "\",\"username\":\"" + username + "\",\"email\":\"" + username
					+ "@example.com\",\"phoneNumber\":\"+905550000123\",\"role\":\"" + role + "\",\"approvalLevel\":"
					+ level + "}"));
		assertThat(added).hasStatus(201);
		return new Added(read(added, "$.user.id"), username);
	}

	/** Closes the user; closing one who is closed already changes nothing. */
	private void closeUser(Added user) {
		assertThat(demo.as("admin", mvc.post().uri("/api/admin/users/{id}/close", user.id()))).hasStatus(204);
	}

	/** Makes the messages of the request due, for a test that does not wait for their time. */
	private void dueNow(RequestId id) {
		jdbc.update("UPDATE notification_message SET next_attempt_at = ? WHERE request_id = ?",
				OffsetDateTime.ofInstant(Instant.now().minusSeconds(1), ZoneOffset.UTC), id.value());
	}

	/**
	 * Moves the deadline of the request, and of its messages, which carry it, to a second ago, and returns it: the time
	 * that the request waits for a decision has run out. The expiry does not run in tests, so the request stays pending.
	 */
	private Instant deadlinePassed(RequestId id) {
		Instant deadline = Instant.now().minusSeconds(1);
		OffsetDateTime at = OffsetDateTime.ofInstant(deadline, ZoneOffset.UTC);
		jdbc.update("UPDATE approval_request SET deadline = ? WHERE id = ?", at, id.value());
		jdbc.update("UPDATE notification_message SET deadline = ?, give_up_at = ? WHERE request_id = ?", at, at,
				id.value());
		return deadline;
	}

	/**
	 * The code the demo shows {@code username}, which the server takes. The codes of this database are this test's
	 * alone: what was used is forgotten here when the person is shown none.
	 */
	private String code(String username) throws UnsupportedEncodingException {
		String code = shownCode(username);
		if (code == null) {
			jdbc.update("UPDATE user_code SET last_step = NULL, failures = 0, locked_until = NULL "
					+ "WHERE user_id = (SELECT id FROM app_user WHERE username = ?)", username);
			code = shownCode(username);
		}
		assertThat(code).as("the demo code of %s", username).isNotNull();
		return code;
	}

	private String shownCode(String username) throws UnsupportedEncodingException {
		MvcTestResult shown = demo.as(username, mvc.get().uri("/api/auth/code/demo"));
		assertThat(shown).hasStatusOk();
		return JsonPath.read(shown.getResponse().getContentAsString(), "$.code");
	}

	// What reads the table

	private List<Row> rows(RequestId id) {
		return jdbc.query("SELECT * FROM notification_message WHERE request_id = ? ORDER BY recipient_name, channel",
				MessageDeliveryTests::row, id.value());
	}

	private List<Row> rows(RequestId id, String channel) {
		return rows(id).stream().filter(row -> row.channel().equals(channel)).toList();
	}

	/** The rows of the request, once each of them is as {@code expected} says. The planner writes them all at once. */
	private List<Row> awaitRows(RequestId id, Predicate<Row> expected) {
		await().atMost(PATIENCE).until(() -> {
			List<Row> rows = rows(id);
			return !rows.isEmpty() && rows.stream().allMatch(expected);
		});
		return rows(id);
	}

	/** The alerts of the admins' changes made to what is called {@code targetName}, once each is as expected. */
	private List<Row> awaitAlerts(String targetName, Predicate<Row> expected) {
		String query = "SELECT * FROM notification_message WHERE kind = 'ADMIN_ACTION' AND target_name = ? "
				+ "ORDER BY recipient_name, channel";
		await().atMost(PATIENCE).until(() -> {
			List<Row> rows = jdbc.query(query, MessageDeliveryTests::row, targetName);
			return !rows.isEmpty() && rows.stream().allMatch(expected);
		});
		return jdbc.query(query, MessageDeliveryTests::row, targetName);
	}

	private List<Row> awaitRows(RequestId id, String channel, Predicate<Row> expected) {
		await().atMost(PATIENCE).until(() -> {
			List<Row> rows = rows(id, channel);
			return !rows.isEmpty() && rows.stream().allMatch(expected);
		});
		return rows(id, channel);
	}

	private static Row row(ResultSet rs, int rowNumber) throws SQLException {
		return new Row(rs.getObject("id", UUID.class), rs.getString("kind"), rs.getString("channel"),
				rs.getObject("recipient_id", UUID.class), rs.getString("address"), rs.getString("delivery"),
				rs.getInt("attempts"), instant(rs, "next_attempt_at"), instant(rs, "give_up_at"),
				instant(rs, "sent_at"), rs.getString("last_error"));
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime time = rs.getObject(column, OffsetDateTime.class);
		return time == null ? null : time.toInstant();
	}

	private static String subjectOf(MimeMessage mail) {
		try {
			return mail.getSubject();
		}
		catch (MessagingException e) {
			throw new IllegalStateException(e);
		}
	}

	private static String addressOf(MimeMessage mail) {
		try {
			return ((InternetAddress) mail.getRecipients(RecipientType.TO)[0]).getAddress();
		}
		catch (MessagingException e) {
			throw new IllegalStateException(e);
		}
	}

	// The database of this test

	/** Makes an empty database on the shared PostgreSQL, and returns its name. The application migrates it. */
	private static String newDatabase() {
		String name = "delivery_" + UUID.randomUUID().toString().replace("-", "");
		try (Connection connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
				POSTGRES.getPassword()); Statement statement = connection.createStatement()) {
			statement.execute("CREATE DATABASE " + name);
		}
		catch (SQLException e) {
			throw new IllegalStateException("The database " + name + " could not be made", e);
		}
		return name;
	}

	private static String urlOf(String database) {
		return "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + database;
	}

	private static int closedPort() {
		try (ServerSocket closed = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
			return closed.getLocalPort();
		}
		catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	// The senders

	/** The test's own senders, which take the place of the installation's. */
	@TestConfiguration(proxyBeanMethods = false)
	static class Senders {

		@Bean
		@Primary
		Mailbox mailbox() {
			return new Mailbox();
		}

		@Bean
		@Primary
		Phone phone() {
			return new Phone();
		}
	}

	/**
	 * A mail sender that keeps what it is handed instead of sending it, and refuses the e-mails about the titles it is
	 * told to, as a server that is down would. It writes the headers of each message it takes, as the real one does.
	 */
	static final class Mailbox extends JavaMailSenderImpl {

		private final List<MimeMessage> tried = new CopyOnWriteArrayList<>();
		private final List<MimeMessage> delivered = new CopyOnWriteArrayList<>();
		private final Set<String> refused = ConcurrentHashMap.newKeySet();

		Mailbox() {
			// as the product's sender has it: the Message-ID takes this address's domain, and no host-name lookup runs
			Properties properties = new Properties();
			properties.setProperty("mail.from", EmailConfiguration.addressToSendFrom(FROM).getAddress());
			setJavaMailProperties(properties);
		}

		void refuse(String title) {
			refused.add(title);
		}

		void accept(String title) {
			refused.remove(title);
		}

		@Override
		protected void doSend(MimeMessage[] mimeMessages, Object[] originalMessages) {
			for (MimeMessage message : mimeMessages) {
				String subject = subjectOf(message);
				tried.add(message);
				if (refused.stream().anyMatch(subject::contains)) {
					throw new MailSendException(REFUSAL);
				}
				try {
					message.saveChanges();
				}
				catch (MessagingException e) {
					throw new MailPreparationException(e);
				}
				delivered.add(message);
			}
		}

		List<MimeMessage> tried(String title) {
			return tried.stream().filter(mail -> subjectOf(mail).contains(title)).toList();
		}

		List<MimeMessage> delivered(String title) {
			return delivered.stream().filter(mail -> subjectOf(mail).contains(title)).toList();
		}

		MimeMessage delivered(String title, String address) {
			return delivered(title).stream()
				.filter(mail -> addressOf(mail).equals(address))
				.findFirst()
				.orElseThrow(() -> new AssertionError("no e-mail to " + address + " about " + title));
		}
	}

	/**
	 * An SMS sender that keeps the texts it is handed, and holds those about a title it is told to, until the test lets
	 * go: a provider that does not answer.
	 */
	static final class Phone implements SmsSender {

		record Text(String to, String text) {
		}

		private final List<Text> tried = new CopyOnWriteArrayList<>();
		private final List<Text> delivered = new CopyOnWriteArrayList<>();
		private final Map<String, CountDownLatch> held = new ConcurrentHashMap<>();
		private final Set<String> holding = ConcurrentHashMap.newKeySet();

		/** Holds every text about {@code title} until {@code release} is counted down. */
		void hold(String title, CountDownLatch release) {
			held.put(title, release);
		}

		/** Whether a text about {@code title} is in this sender's hands at this moment. */
		boolean holding(String title) {
			return holding.contains(title);
		}

		@Override
		public void send(String phoneNumber, String text) {
			Text handed = new Text(phoneNumber, text);
			tried.add(handed);
			held.forEach((title, release) -> {
				if (text.contains(title)) {
					holding.add(title);
					try {
						release.await(30, TimeUnit.SECONDS);
					}
					catch (InterruptedException e) {
						Thread.currentThread().interrupt();
					}
					finally {
						holding.remove(title);
					}
				}
			});
			delivered.add(handed);
		}

		List<Text> tried(String title) {
			return tried.stream().filter(text -> text.text().contains(title)).toList();
		}

		List<Text> delivered(String title) {
			return delivered.stream().filter(text -> text.text().contains(title)).toList();
		}
	}
}

package io.github.dmlpyunus.approvalsystem.notification;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static io.github.dmlpyunus.approvalsystem.integration.DemoSystems.ANNOUNCEMENTS_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import io.github.dmlpyunus.approvalsystem.DemoCodes;
import io.github.dmlpyunus.approvalsystem.DemoLogin;
import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalReminderDue;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalReminderDue.Reminder;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalEvents.ApprovalRequested;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalPolicy;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalView;
import io.github.dmlpyunus.approvalsystem.approval.Quorum;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Target;
import io.github.dmlpyunus.approvalsystem.audit.AuditAction;
import io.github.dmlpyunus.approvalsystem.identity.Contacts;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import io.github.dmlpyunus.approvalsystem.identity.UserLookup;
import io.github.dmlpyunus.approvalsystem.notification.LiveMessages.InboxChanged;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Who is told what, planned from the engine's events and read back from the table. The demo data is on, the mail host
 * is set and there is no SMS sender, so an e-mail waits to be sent and a text has no sender. The database is shared
 * with the other tests: every test works on a request of its own and looks at the rows of that request only, and an
 * approver or an admin that another test left behind is among the recipients, so the recipients are compared with who
 * is eligible or active, and the demo people are checked by name.
 * <p>
 * The events of the engine are driven through the services: an announcement or an order, a decision, a bypass. The
 * reminder is published by hand in a transaction, since the job that publishes it is off in tests. What no demo can
 * make, a reduced quorum or a request that nobody may approve, is handed to the planner as an event, in a transaction
 * and on the test's own thread, so that a failure is the test's and not an async method's that nobody sees.
 * <p>
 * An admin's change is made through the API where the demo lets it be, adding a user and opening one again, and is
 * otherwise handed to the planner the same way: a reset asks for real use, and a level's rule or a system would be
 * every test's. Its alerts are found by the name of what it was made to, or by an admin the test added.
 */
@SpringBootTest(properties = { "app.notifications.mail.host=mail.test", "app.notifications.mail.from=onay@mail.test" })
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, MessagePlannerTests.Heard.class })
class MessagePlannerTests {

	// 1,000 x 60.00 = 60,000 TL: level 3, two approvals from approvers at level 3 or above
	static final String LEVEL_3_ORDER = "{\"symbol\":\"TUPRS\",\"side\":\"SELL\",\"quantity\":1000,\"price\":60.00}";

	static final String PHONE = "+905550000123";

	static final RowMapper<Row> ROW = MessagePlannerTests::row;

	@Autowired MockMvcTester mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired ApprovalService approvals;
	@Autowired MessagePlanner planner;
	@Autowired MessageRepository messages;
	@Autowired ApplicationEventPublisher events;
	@Autowired TransactionTemplate transactions;
	@Autowired Contacts contacts;
	@Autowired UserLookup users;
	@Autowired Heard heard;

	DemoLogin demo;

	@BeforeEach
	void setUp() {
		demo = new DemoLogin(mvc);
	}

	/** A message as the table keeps it. */
	record Row(UUID id, String eventKey, String kind, String channel, UUID recipientId, String recipientName,
			String address, UUID requestId, String requestType, String requestTitle, Instant deadline,
			Instant createdAt, String delivery, int attempts, Instant nextAttemptAt, Instant giveUpAt, String actorName,
			String action, String targetType, String targetName) {
	}

	// New requests

	@Test
	void aNewRequestIsMailedToEachEligibleApprover() {
		Instant before = Instant.now();
		RequestId id = placeOrder();

		List<Row> rows = awaitRows(id);

		// at level 3, approver3 and the levels above it are eligible, approver2 is not
		Set<UUID> eligible = approvals.eligibleApprovers(id).stream().map(UserId::value).collect(Collectors.toSet());
		assertThat(eligible).contains(DemoUsers.APPROVER_LEVEL_3, DemoUsers.APPROVER_LEVEL_4, DemoUsers.APPROVER_LEVEL_5)
			.doesNotContain(DemoUsers.APPROVER_LEVEL_2);
		// one e-mail each, and no text: level 3 has no SMS
		assertThat(rows).extracting(Row::kind).containsOnly("NEW_REQUEST");
		assertThat(rows).extracting(Row::channel).containsOnly("EMAIL");
		assertThat(rows).extracting(Row::recipientId).containsExactlyInAnyOrderElementsOf(eligible);
		// nobody else hears of it: not the lower approver, the one who asked, the admin
		assertThat(rows).extracting(Row::recipientId)
			.doesNotContain(DemoUsers.APPROVER_LEVEL_2, DemoUsers.TRADER, DemoUsers.REQUESTER, DemoUsers.ADMIN);

		// what a message keeps, for one of them: the facts as they are now, not the text
		ApprovalView request = approvals.view(id);
		Row zeynep = rowOf(rows, DemoUsers.APPROVER_LEVEL_3, "EMAIL");
		assertThat(zeynep.recipientName()).isEqualTo("Zeynep Çelik");
		assertThat(zeynep.address()).isEqualTo("approver3@example.com");
		assertThat(zeynep.requestId()).isEqualTo(id.value());
		assertThat(zeynep.requestType()).isEqualTo("trade-order");
		assertThat(zeynep.requestTitle()).isEqualTo("TUPRS SELL 1000 @ 60.00");
		assertThat(zeynep.deadline()).isCloseTo(request.deadline(), within(1, ChronoUnit.MILLIS));
		assertThat(zeynep.eventKey()).isEqualTo(id.value() + "/NEW_REQUEST");
		assertThat(zeynep.createdAt()).isBetween(before, Instant.now());
		// it waits, since the mail host is set; it has not been tried, and is due at once; it is of use until the
		// request's deadline
		assertThat(zeynep.delivery()).isEqualTo("WAITING");
		assertThat(zeynep.attempts()).isZero();
		assertThat(zeynep.nextAttemptAt()).isEqualTo(zeynep.createdAt());
		assertThat(zeynep.giveUpAt()).isEqualTo(zeynep.deadline());
	}

	@Test
	void atAnSmsLevelTheApproversAreTextedToo() {
		RequestId id = announce(4);

		List<Row> rows = awaitRows(id);

		Set<UUID> eligible = approvals.eligibleApprovers(id).stream().map(UserId::value).collect(Collectors.toSet());
		assertThat(eligible).contains(DemoUsers.APPROVER_LEVEL_4, DemoUsers.APPROVER_LEVEL_5)
			.doesNotContain(DemoUsers.APPROVER_LEVEL_3, DemoUsers.APPROVER_LEVEL_2);
		assertThat(rows).extracting(Row::kind).containsOnly("NEW_REQUEST");
		// an e-mail and a text for each of them
		assertThat(rows).hasSize(eligible.size() * 2);
		for (UUID approver : eligible) {
			assertThat(rows).filteredOn(row -> row.recipientId().equals(approver)).extracting(Row::channel)
				.containsExactlyInAnyOrder("EMAIL", "SMS");
		}
		// the text goes to the phone, the e-mail to the address
		Row email = rowOf(rows, DemoUsers.APPROVER_LEVEL_4, "EMAIL");
		Row text = rowOf(rows, DemoUsers.APPROVER_LEVEL_4, "SMS");
		assertThat(email.address()).isEqualTo("approver4@example.com");
		assertThat(text.address()).isEqualTo("+905550000014");
		assertThat(text.recipientName()).isEqualTo("Mert Kaya");
		assertThat(text.requestType()).isEqualTo("announcement");
		assertThat(text.requestTitle()).isEqualTo("Bakım duyurusu");
		assertThat(text.eventKey()).isEqualTo(id.value() + "/NEW_REQUEST");
		assertThat(text.giveUpAt()).isEqualTo(text.deadline());
		// nothing sends texts here, so the text waits for no one; the e-mail has a sender
		assertThat(text.delivery()).isEqualTo("NO_SENDER");
		assertThat(text.nextAttemptAt()).isNull();
		assertThat(email.delivery()).isEqualTo("WAITING");
	}

	@Test
	void aRequestThatNeedsNoApprovalMessagesNobody() {
		RequestId id = announce(0);

		assertThat(approvals.statusOf(id).name()).isEqualTo("APPROVED");
		await().during(Duration.ofMillis(700)).atMost(Duration.ofSeconds(10))
			.untilAsserted(() -> assertThat(rows(id)).isEmpty());
	}

	// Reminders

	@Test
	void aReminderReachesOnlyThoseWhoHaveNotDecided() {
		RequestId id = announce(3);
		awaitRows(id);
		// approver3 has decided, and the request, which needs two approvals, waits for the others
		approvals.approve(id, new UserId(DemoUsers.APPROVER_LEVEL_3));
		ApprovalView request = approvals.view(id);

		remind(request, Reminder.FIRST, false, DemoUsers.APPROVER_LEVEL_4, DemoUsers.APPROVER_LEVEL_5);

		List<Row> reminders = awaitRows(id, "FIRST_REMINDER");
		assertThat(reminders).extracting(Row::recipientId)
			.containsExactlyInAnyOrder(DemoUsers.APPROVER_LEVEL_4, DemoUsers.APPROVER_LEVEL_5);
		assertThat(reminders).extracting(Row::channel).containsOnly("EMAIL");
		Row row = rowOf(reminders, DemoUsers.APPROVER_LEVEL_5, "EMAIL");
		assertThat(row.recipientName()).isEqualTo("Elif Demir");
		assertThat(row.address()).isEqualTo("approver5@example.com");
		assertThat(row.eventKey()).isEqualTo(id.value() + "/FIRST_REMINDER");
		// the title is not in the event: it is read from the request
		assertThat(row.requestTitle()).isEqualTo("Bakım duyurusu");
		assertThat(row.requestType()).isEqualTo("announcement");
		// the deadline is the event's, and the reminder is of use until it
		assertThat(row.deadline()).isCloseTo(request.deadline(), within(1, ChronoUnit.MILLIS));
		assertThat(row.giveUpAt()).isEqualTo(row.deadline());
		assertThat(row.delivery()).isEqualTo("WAITING");
	}

	@Test
	void theFirstReminderKeepsTheLevelsChannelsAndTheSecondTextsEveryone() {
		// level 3 has no SMS: the first reminder is an e-mail, the second an e-mail and a text
		RequestId level3 = announce(3);
		awaitRows(level3);
		ApprovalView atLevel3 = approvals.view(level3);

		remind(atLevel3, Reminder.FIRST, false, DemoUsers.APPROVER_LEVEL_4, DemoUsers.APPROVER_LEVEL_5);
		List<Row> first = awaitRows(level3, "FIRST_REMINDER");
		assertThat(first).extracting(Row::channel).containsOnly("EMAIL");

		remind(atLevel3, Reminder.SECOND, false, DemoUsers.APPROVER_LEVEL_4, DemoUsers.APPROVER_LEVEL_5);
		List<Row> second = awaitRows(level3, "SECOND_REMINDER");
		assertThat(second).hasSize(4);
		for (UUID approver : List.of(DemoUsers.APPROVER_LEVEL_4, DemoUsers.APPROVER_LEVEL_5)) {
			assertThat(second).filteredOn(row -> row.recipientId().equals(approver)).extracting(Row::channel)
				.containsExactlyInAnyOrder("EMAIL", "SMS");
		}
		assertThat(rowOf(second, DemoUsers.APPROVER_LEVEL_4, "SMS").address()).isEqualTo("+905550000014");
		assertThat(rowOf(second, DemoUsers.APPROVER_LEVEL_4, "SMS").eventKey())
			.isEqualTo(level3.value() + "/SECOND_REMINDER");
		// the first one was not touched by the second
		assertThat(rows(level3, "FIRST_REMINDER")).hasSize(2);

		// level 4 has SMS: even the first reminder is texted
		RequestId level4 = announce(4);
		awaitRows(level4);
		remind(approvals.view(level4), Reminder.FIRST, true, DemoUsers.APPROVER_LEVEL_4, DemoUsers.APPROVER_LEVEL_5);
		List<Row> firstAtLevel4 = awaitRows(level4, "FIRST_REMINDER");
		assertThat(firstAtLevel4).hasSize(4);
		assertThat(firstAtLevel4).extracting(Row::channel).containsExactlyInAnyOrder("EMAIL", "EMAIL", "SMS", "SMS");
	}

	// Admins

	@Test
	void aBypassReachesEveryOtherAdmin() {
		Added second = addAdmin("Ikinci Yönetici");
		try {
			RequestId id = announce(3);
			awaitRows(id);

			bypassAsAdmin(id);

			List<Row> alerts = awaitRows(id, "BYPASS");
			// every active admin but the one who bypassed: the one just added, and whoever else is left
			Set<UUID> others = activeAdmins();
			others.remove(DemoUsers.ADMIN);
			assertThat(others).contains(second.uuid());
			assertThat(alerts).extracting(Row::recipientId).doesNotContain(DemoUsers.ADMIN);
			// an e-mail and a text each
			assertThat(alerts).hasSize(others.size() * 2);
			for (UUID admin : others) {
				assertThat(alerts).filteredOn(row -> row.recipientId().equals(admin)).extracting(Row::channel)
					.containsExactlyInAnyOrder("EMAIL", "SMS");
			}
			Row email = rowOf(alerts, second.uuid(), "EMAIL");
			Row text = rowOf(alerts, second.uuid(), "SMS");
			assertThat(email.recipientName()).isEqualTo("Ikinci Yönetici");
			assertThat(email.address()).isEqualTo(second.email());
			assertThat(text.address()).isEqualTo(PHONE);
			assertThat(email.eventKey()).isEqualTo(id.value() + "/BYPASS");
			assertThat(email.requestType()).isEqualTo("announcement");
			assertThat(email.requestTitle()).isEqualTo("Bakım duyurusu");
			// the request is settled, and the message still names its deadline, which is read from the request
			assertThat(email.deadline()).isCloseTo(approvals.view(id).deadline(), within(1, ChronoUnit.MILLIS));
			// an alert is of use for a day from now, not until that deadline
			assertThat(email.giveUpAt()).isEqualTo(email.createdAt().plus(Duration.ofHours(24)));
			assertThat(text.giveUpAt()).isEqualTo(text.createdAt().plus(Duration.ofHours(24)));
		}
		finally {
			closeUser(second);
		}
	}

	@Test
	void anApprovalThatIsNoBypassIsNoNewsToTheAdmins() {
		RequestId id = announce(3);
		awaitRows(id);

		approvals.approve(id, new UserId(DemoUsers.APPROVER_LEVEL_3));
		approvals.approve(id, new UserId(DemoUsers.APPROVER_LEVEL_4));

		assertThat(approvals.statusOf(id).name()).isEqualTo("APPROVED");
		await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(10))
			.untilAsserted(() -> assertThat(rows(id)).extracting(Row::kind).containsOnly("NEW_REQUEST"));
	}

	@Test
	void aReducedQuorumAndARequestWithNoApproverReachTheAdmins() {
		// no demo can make either: the quorum asks for two and one approver is eligible, and nobody is eligible
		RequestId reduced = RequestId.random();
		handOver(requested(reduced, Set.of(DemoUsers.APPROVER_LEVEL_3), new Quorum(1, 1, false, true), false,
				"Fiyat değişikliği"));
		RequestId nobody = RequestId.random();
		handOver(requested(nobody, Set.of(), new Quorum(0, 1, false, false), true, "Toplu duyuru"));

		List<Row> reducedRows = awaitRows(reduced);
		List<Row> nobodyRows = awaitRows(nobody);

		Set<UUID> admins = activeAdmins();
		assertThat(admins).contains(DemoUsers.ADMIN);
		// the one eligible approver is told of the request as always; each admin is told it is decided by less
		assertThat(reducedRows).filteredOn(row -> row.kind().equals("NEW_REQUEST")).extracting(Row::recipientId)
			.containsExactly(DemoUsers.APPROVER_LEVEL_3);
		List<Row> reducedAlerts = reducedRows.stream().filter(row -> row.kind().equals("QUORUM_REDUCED")).toList();
		assertThat(reducedAlerts).extracting(Row::recipientId).containsExactlyInAnyOrderElementsOf(admins);
		// an e-mail only, whatever the level's SMS
		assertThat(reducedAlerts).extracting(Row::channel).containsOnly("EMAIL");
		Row alert = rowOf(reducedAlerts, DemoUsers.ADMIN, "EMAIL");
		assertThat(alert.recipientName()).isEqualTo("Umut Aydın");
		assertThat(alert.address()).isEqualTo("admin@example.com");
		assertThat(alert.eventKey()).isEqualTo(reduced.value() + "/QUORUM_REDUCED");
		assertThat(alert.requestTitle()).isEqualTo("Fiyat değişikliği");
		assertThat(alert.giveUpAt()).isEqualTo(alert.createdAt().plus(Duration.ofHours(24)));
		assertThat(alert.delivery()).isEqualTo("WAITING");

		// nobody is eligible: nobody is told of the request, and every admin that nobody can approve it
		assertThat(nobodyRows).extracting(Row::kind).containsOnly("NO_APPROVER");
		assertThat(nobodyRows).extracting(Row::channel).containsOnly("EMAIL");
		assertThat(nobodyRows).extracting(Row::recipientId).containsExactlyInAnyOrderElementsOf(admins);
		assertThat(rowOf(nobodyRows, DemoUsers.ADMIN, "EMAIL").eventKey()).isEqualTo(nobody.value() + "/NO_APPROVER");
	}

	// Admins' changes

	@Test
	void aChangeThatTakesTheAdminsCodeReachesEveryOtherOpenAdminByEmailAndSms() {
		Added second = addAdmin("Uyarı Yöneticisi");
		Added closed = addAdmin("Kapalı Uyarı Yöneticisi");
		closeUser(closed);
		String name = unique("Yeni Onaycı");
		Instant before = Instant.now();
		// the demo admin adds an approver, which takes their code
		Added approver = addUser("APPROVER", 3, name);
		try {
			List<Row> alerts = awaitAlerts(name);

			// every admin who is open but the one who made it, by e-mail and by SMS
			Set<UUID> others = activeAdmins();
			others.remove(DemoUsers.ADMIN);
			assertThat(others).contains(second.uuid()).doesNotContain(closed.uuid());
			assertThat(alerts).hasSize(others.size() * 2);
			for (UUID admin : others) {
				assertThat(alerts).filteredOn(row -> row.recipientId().equals(admin)).extracting(Row::channel)
					.containsExactlyInAnyOrder("EMAIL", "SMS");
			}
			assertThat(alerts).extracting(Row::recipientId).doesNotContain(DemoUsers.ADMIN, closed.uuid());

			// what it keeps: who made which change, and to whom, and no request
			Row email = rowOf(alerts, second.uuid(), "EMAIL");
			Row text = rowOf(alerts, second.uuid(), "SMS");
			assertThat(email.kind()).isEqualTo("ADMIN_ACTION");
			assertThat(email.recipientName()).isEqualTo("Uyarı Yöneticisi");
			assertThat(email.address()).isEqualTo(second.email());
			assertThat(text.address()).isEqualTo(PHONE);
			assertThat(email.actorName()).isEqualTo("Umut Aydın");
			assertThat(email.action()).isEqualTo("USER_ADDED");
			assertThat(email.targetType()).isEqualTo("user");
			assertThat(email.targetName()).isEqualTo(name);
			assertThat(email.requestId()).isNull();
			assertThat(email.requestType()).isNull();
			assertThat(email.requestTitle()).isNull();
			assertThat(email.deadline()).isNull();
			assertThat(email.eventKey()).isEqualTo(text.eventKey()).contains(approver.id());
			// the e-mail waits for the mail host, the text has no sender; it is of use for a day
			assertThat(email.delivery()).isEqualTo("WAITING");
			assertThat(text.delivery()).isEqualTo("NO_SENDER");
			assertThat(email.createdAt()).isBetween(before, Instant.now());
			assertThat(email.giveUpAt()).isEqualTo(email.createdAt().plus(Duration.ofHours(24)));
		}
		finally {
			closeUser(approver);
			closeUser(second);
		}
	}

	/**
	 * The changes that are handed over are found by their own event, so that an alert of an earlier test, which its
	 * listener may write late, to every admin who is open by then, is not taken for one of them.
	 */
	@Test
	void eachOfTheOtherChangesThatTakeTheAdminsCodeReachesTheOtherAdmins() {
		Added second = addAdmin("Değişiklik Yöneticisi");
		try {
			// the resets ask for real use, and a rule or a system would be every test's: their events are handed over
			String suffix = UUID.randomUUID().toString().substring(0, 8);
			List<AdminChange> changes = List.of(
					change(AuditAction.PASSWORD_RESET, "user", UUID.randomUUID().toString(), "Şifresi Giden " + suffix),
					change(AuditAction.CODE_RESET, "user", UUID.randomUUID().toString(), "Telefonu Giden " + suffix),
					change(AuditAction.SYSTEM_ADDED, "system", UUID.randomUUID().toString(), "Kargo " + suffix),
					change(AuditAction.SYSTEM_KEY_RENEWED, "system", UUID.randomUUID().toString(), "Fatura " + suffix),
					change(AuditAction.SYSTEM_REOPENED, "system", UUID.randomUUID().toString(), "Depo " + suffix),
					change(AuditAction.RULE_CHANGED, "level", "4", "High"));
			changes.forEach(this::handOver);

			for (AdminChange change : changes) {
				// a level is told by its number: the name it has is the database's, in English
				String target = change.target().type().equals("level") ? change.target().id() : change.target().name();
				assertThat(alertsOf(change)).as(change.action().name())
					.filteredOn(row -> row.recipientId().equals(second.uuid()))
					.allSatisfy(row -> {
						assertThat(row.action()).isEqualTo(change.action().name());
						assertThat(row.targetType()).isEqualTo(change.target().type());
						assertThat(row.targetName()).isEqualTo(target);
						assertThat(row.actorName()).isEqualTo("Umut Aydın");
					})
					.extracting(Row::channel)
					.containsExactlyInAnyOrder("EMAIL", "SMS");
			}
		}
		finally {
			closeUser(second);
		}
	}

	/**
	 * What takes no code and neither moves where a person's alerts go nor closes a person who gets them tells nobody. It
	 * is checked by what the test made the changes to, as another test's alert may reach every admin meanwhile.
	 */
	@Test
	void aChangeThatTakesNoCodeTellsNobody() {
		// an admin besides the one who makes the changes, who would be told
		Added second = addAdmin("Kodsuz Yöneticisi");
		String traderName = unique("Kodsuz Yatırımcı");
		String requesterName = unique("Kodsuz Talep Sahibi");
		String approverName = unique("Kodsuz Onaycı");
		// a trader or a requester is added, opened again and closed without a code
		Added trader = addUser("TRADER", null, traderName);
		Added requester = addUser("REQUESTER", null, requesterName);
		Added approver = addUser("APPROVER", 3, approverName);
		try {
			closeUser(trader);
			assertThat(demo.as("admin", mvc.post().uri("/api/admin/users/{id}/reopen", trader.id()))).hasStatus(204);
			// a trader's e-mail address and phone number change, and an approver's level and name, but not where they
			// are reached
			assertThat(changeUser(trader, traderName, "other-" + trader.email(), "+905550000999", null))
				.hasStatus(200);
			awaitAlerts(approverName);
			String renamed = unique("Yeni Adlı Onaycı");
			assertThat(changeUser(approver, renamed, approver.email(), PHONE, 4)).hasStatus(200);
			// and these changes take no code at all
			List<AdminChange> handed = List.of(
					change(AuditAction.SYSTEM_CHANGED, "system", UUID.randomUUID().toString(), unique("Kodsuz")),
					change(AuditAction.SYSTEM_CLOSED, "system", UUID.randomUUID().toString(), unique("Kodsuz")),
					// a user who is not there gives no code either, and is no approver or admin
					change(AuditAction.USER_ADDED, "user", UUID.randomUUID().toString(), unique("Kimse")),
					change(AuditAction.USER_CLOSED, "user", UUID.randomUUID().toString(), unique("Kimse")),
					new AdminChange(DemoUsers.ADMIN, AuditAction.USER_CHANGED,
							new Target("user", UUID.randomUUID().toString(), unique("Kimse")),
							List.of(new Change("email", "kimse@example.com", "biri@example.com")), Instant.now()));
			handed.forEach(this::handOver);

			await().during(Duration.ofMillis(700)).atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
				assertThat(alerts(traderName)).isEmpty();
				assertThat(alerts(requesterName)).isEmpty();
				assertThat(alerts(renamed)).isEmpty();
				for (AdminChange change : handed) {
					assertThat(alertsOf(change)).as(change.action().name()).isEmpty();
				}
			});
		}
		finally {
			closeUser(trader);
			closeUser(requester);
			closeUser(approver);
			closeUser(second);
		}
	}

	/**
	 * Whoever changes the e-mail address or the phone number of an approver or an admin could move where their alerts go,
	 * so the change is told to every other admin, and to the person, at the address and the number they had: the old
	 * address by e-mail when the address changed, the old number by SMS when the number changed.
	 */
	@Test
	void aNewEmailOrPhoneOfAnApproverOrAnAdminReachesTheOtherAdminsAndTheOldAddress() {
		Added second = addAdmin("Adres Yöneticisi");
		String name = unique("Adresi Değişen Onaycı");
		Added approver = addUser("APPROVER", 3, name);
		String movedName = unique("Telefonu Değişen Yönetici");
		Added moved = addAdmin(movedName);
		try {
			awaitAlerts(name);
			awaitAlerts(movedName);

			// the approver's e-mail address and phone number both change
			assertThat(changeUser(approver, name, "new-" + approver.email(), "+905550000777", 3)).hasStatus(200);

			await().atMost(Duration.ofSeconds(10)).until(() -> changed(name).size() >= 2);
			List<Row> alerts = changed(name);
			assertThat(alerts).filteredOn(row -> row.recipientId().equals(second.uuid()))
				.allSatisfy(row -> {
					assertThat(row.kind()).isEqualTo("ADMIN_ACTION");
					assertThat(row.targetType()).isEqualTo("user");
					assertThat(row.actorName()).isEqualTo("Umut Aydın");
				})
				.extracting(Row::channel, Row::address)
				.containsExactlyInAnyOrder(tuple("EMAIL", second.email()), tuple("SMS", PHONE));
			// the approver hears of it where they were reached before, and not at the new address and number
			assertThat(alerts).filteredOn(row -> row.recipientId().equals(approver.uuid()))
				.extracting(Row::channel, Row::address)
				.containsExactlyInAnyOrder(tuple("EMAIL", approver.email()), tuple("SMS", PHONE));
			assertThat(alerts).extracting(Row::recipientId).doesNotContain(DemoUsers.ADMIN);

			// only an admin's phone number changes: the admin hears of it by SMS, at the number they had
			assertThat(changeUser(moved, movedName, moved.email(), "+905550000888", null)).hasStatus(200);

			await().atMost(Duration.ofSeconds(10)).until(() -> changed(movedName).stream()
				.anyMatch(row -> row.recipientId().equals(moved.uuid()) && row.address().equals(PHONE)));
			assertThat(changed(movedName)).filteredOn(row -> row.recipientId().equals(second.uuid()))
				.extracting(Row::channel).containsExactlyInAnyOrder("EMAIL", "SMS");
			// an admin is among the other admins, at their new number, and hears of it at the old one as well
			assertThat(changed(movedName)).filteredOn(row -> row.recipientId().equals(moved.uuid()))
				.extracting(Row::channel, Row::address)
				.containsExactlyInAnyOrder(tuple("EMAIL", moved.email()), tuple("SMS", "+905550000888"),
						tuple("SMS", PHONE));
		}
		finally {
			closeUser(approver);
			closeUser(moved);
			closeUser(second);
		}
	}

	/**
	 * Whoever closes an approver or an admin could close the admins who would hear of their next change first, so a
	 * closing of one is told to every other admin. The person who was closed is not told: a closed account hears
	 * nothing.
	 */
	@Test
	void closingAnApproverOrAnAdminReachesTheOtherAdmins() {
		Added second = addAdmin("Kapanış Yöneticisi");
		String name = unique("Kapanan Onaycı");
		Added approver = addUser("APPROVER", 3, name);
		try {
			awaitAlerts(name);

			closeUser(approver);

			await().atMost(Duration.ofSeconds(10)).until(() -> alerts(name).stream()
				.anyMatch(row -> row.action().equals("USER_CLOSED")));
			List<Row> closed = alerts(name).stream().filter(row -> row.action().equals("USER_CLOSED")).toList();
			assertThat(closed).filteredOn(row -> row.recipientId().equals(second.uuid()))
				.extracting(Row::channel).containsExactlyInAnyOrder("EMAIL", "SMS");
			assertThat(closed).extracting(Row::recipientId).doesNotContain(DemoUsers.ADMIN, approver.uuid());
		}
		finally {
			closeUser(second);
		}
	}

	/**
	 * Opening a closed system again brings back the key it had, which takes the admin's code, and is told to every other
	 * admin.
	 */
	@Test
	void openingAClosedSystemAgainReachesTheOtherAdmins() {
		Added second = addAdmin("Sistem Yöneticisi");
		String name = unique("Açılan Sistem");
		String code = "planner-" + UUID.randomUUID().toString().substring(0, 8);
		try {
			MvcTestResult added = demo.withCode("admin", mvc.post().uri("/api/admin/systems")
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"name\":\"" + name + "\",\"requestTypeTr\":\"Talep\",\"code\":\"" + code + "\"}"));
			assertThat(added).hasStatus(201);
			String id = read(added, "$.system.id");
			assertThat(demo.as("admin", mvc.post().uri("/api/admin/systems/{id}/close", id))).hasStatus(204);

			assertThat(demo.withCode("admin", mvc.post().uri("/api/admin/systems/{id}/reopen", id))).hasStatus(204);

			await().atMost(Duration.ofSeconds(10)).until(() -> alerts(name).stream()
				.anyMatch(row -> row.action().equals("SYSTEM_REOPENED")));
			assertThat(alerts(name)).filteredOn(row -> row.action().equals("SYSTEM_REOPENED"))
				.filteredOn(row -> row.recipientId().equals(second.uuid()))
				.extracting(Row::channel).containsExactlyInAnyOrder("EMAIL", "SMS");
			// closing a system takes no code, and tells nobody
			assertThat(alerts(name)).extracting(Row::action).doesNotContain("SYSTEM_CLOSED");
			assertThat(demo.as("admin", mvc.post().uri("/api/admin/systems/{id}/close", id))).hasStatus(204);
		}
		finally {
			closeUser(second);
		}
	}

	@Test
	void openingTheClosedAccountOfAnApproverAgainReachesTheOtherAdmins() {
		Added second = addAdmin("Açılış Yöneticisi");
		String name = unique("Açılan Onaycı");
		Added approver = addUser("APPROVER", 3, name);
		try {
			awaitAlerts(name);
			closeUser(approver);

			assertThat(demo.withCode("admin", mvc.post().uri("/api/admin/users/{id}/reopen", approver.id())))
				.hasStatus(204);

			await().atMost(Duration.ofSeconds(10)).until(() -> alerts(name).stream()
				.anyMatch(row -> row.action().equals("USER_REOPENED")));
			assertThat(alerts(name)).filteredOn(row -> row.action().equals("USER_REOPENED"))
				.filteredOn(row -> row.recipientId().equals(second.uuid()))
				.extracting(Row::channel)
				.containsExactlyInAnyOrder("EMAIL", "SMS");
			assertThat(alerts(name)).extracting(Row::recipientId).doesNotContain(DemoUsers.ADMIN);
		}
		finally {
			closeUser(approver);
			closeUser(second);
		}
	}

	@Test
	void aReplayedChangeAddsNoMessage() {
		Added second = addAdmin("Tekrar Yöneticisi");
		try {
			AdminChange event = change(AuditAction.PASSWORD_RESET, "user", UUID.randomUUID().toString(),
					unique("Tekrar"));
			handOver(event);
			List<Row> alerts = alerts(event.target().name());
			assertThat(alerts).isNotEmpty();

			// handed over again, as after a failure: it is no error, and adds nothing
			handOver(event);
			handOver(event);

			assertThat(alerts(event.target().name())).containsExactlyInAnyOrderElementsOf(alerts);
		}
		finally {
			closeUser(second);
		}
	}

	// Replays, closed people, old events

	@Test
	void aReplayedEventAddsNoMessage() {
		RequestId id = announce(4);
		List<Row> rows = awaitRows(id);
		ApprovalRequested event = heard.requested(id);

		// the engine's event is handed over again, as it is after a failure: it is no error, and adds nothing
		handOver(event);
		handOver(event);

		assertThat(rows(id)).containsExactlyInAnyOrderElementsOf(rows);
	}

	@Test
	void aMessageThatIsThereAlreadyIsNotAddedAgain() {
		RequestId id = RequestId.random();
		Instant now = Instant.now();
		Message first = message(id, now);
		Message again = message(id, now);

		// two messages for the same event, person and channel: the first is added, and the second is not, though it
		// has an id of its own
		boolean[] added = new boolean[2];
		transactions.executeWithoutResult(status -> {
			added[0] = messages.addIfNew(first);
			added[1] = messages.addIfNew(again);
		});

		assertThat(added).containsExactly(true, false);
		assertThat(rows(id)).singleElement().extracting(Row::id).isEqualTo(first.id());
		// another channel of the same person and event is another message
		Message text = new Message(id.value() + "/NEW_REQUEST", MessageKind.NEW_REQUEST, Channel.SMS,
				DemoUsers.APPROVER_LEVEL_4, "Mert Kaya", "+905550000014", id.value(), "announcement", "Bakım duyurusu",
				now.plus(Duration.ofMinutes(30)), now, Delivery.NO_SENDER, now.plus(Duration.ofMinutes(30)));
		Boolean textAdded = transactions.execute(status -> messages.addIfNew(text));
		assertThat(textAdded).isTrue();
		assertThat(rows(id)).hasSize(2);
	}

	@Test
	void aClosedPersonGetsNothing() {
		Added approver = addUser("APPROVER", 3, "Kapalı Onaycı");
		Added admin = addAdmin("Kapalı Yönetici");
		closeUser(approver);
		closeUser(admin);
		UUID unknown = UUID.randomUUID();

		RequestId id = RequestId.random();
		handOver(requested(id, Set.of(approver.uuid(), DemoUsers.APPROVER_LEVEL_3, unknown),
				new Quorum(2, 2, false, true), true, "Bakım duyurusu"));

		List<Row> rows = awaitRows(id);
		// of the three that were eligible, only the one who is open and known is told
		assertThat(rows).filteredOn(row -> row.kind().equals("NEW_REQUEST")).extracting(Row::recipientId)
			.containsOnly(DemoUsers.APPROVER_LEVEL_3);
		assertThat(rows).extracting(Row::recipientId).doesNotContain(approver.uuid(), unknown);
		// and the admins who are told are the ones who are open
		assertThat(rows).filteredOn(row -> row.kind().equals("QUORUM_REDUCED")).extracting(Row::recipientId)
			.containsExactlyInAnyOrderElementsOf(activeAdmins())
			.doesNotContain(admin.uuid());
	}

	@Test
	void aRequestWithoutATitleIsMessagedWithAnEmptyOne() {
		// a request stored before the title existed (V11) and handed over again has a null title
		RequestId id = RequestId.random();
		handOver(requested(id, Set.of(DemoUsers.APPROVER_LEVEL_3), new Quorum(1, 1, false, false), false, null));

		List<Row> rows = awaitRows(id);

		assertThat(rows).singleElement().satisfies(row -> {
			assertThat(row.recipientId()).isEqualTo(DemoUsers.APPROVER_LEVEL_3);
			assertThat(row.requestTitle()).isEmpty();
		});
	}

	@Test
	void nothingIsKeptWhenNoChannelIsKept() {
		// the demo data is off and nothing sends: no message is of use, so none is written
		MessageRepository messages = mock(MessageRepository.class);
		Channels none = new Channels(false, "", new StaticListableBeanFactory().getBeanProvider(SmsSender.class));
		ApprovalService unused = mock(ApprovalService.class);
		LiveUpdates live = mock(LiveUpdates.class);
		MessagePlanner unkept = new MessagePlanner(messages, contacts, users, none, unused, Clock.systemUTC(), live);

		unkept.on(requested(RequestId.random(), Set.of(DemoUsers.APPROVER_LEVEL_4), new Quorum(1, 1, false, true), true,
				"Bakım duyurusu"));

		verifyNoInteractions(messages, live);
	}

	// The live message to the test boxes

	@Test
	void eachPersonWhoGotAMessageIsToldOnceAndOnlyWhenTheMessagesAreCommitted() {
		LiveUpdates live = mock(LiveUpdates.class);
		MessagePlanner planner = plannerThatWrites(true, true, live);
		ApprovalRequested event = requested(RequestId.random(),
				Set.of(DemoUsers.APPROVER_LEVEL_4, DemoUsers.APPROVER_LEVEL_5), new Quorum(2, 2, false, false), true,
				"Bakım duyurusu");

		transactions.executeWithoutResult(status -> {
			planner.on(event);

			// written, not committed: a person who looked now would find nothing
			verifyNoInteractions(live);
		});

		// each of the two had an e-mail and a text, and was told once; the admins had none for a plain request
		verify(live).toUser(new UserId(DemoUsers.APPROVER_LEVEL_4), "inbox", new InboxChanged());
		verify(live).toUser(new UserId(DemoUsers.APPROVER_LEVEL_5), "inbox", new InboxChanged());
		verifyNoMoreInteractions(live);
	}

	@Test
	void nobodyIsToldOfMessagesThatWereRolledBack() {
		LiveUpdates live = mock(LiveUpdates.class);
		MessagePlanner planner = plannerThatWrites(true, true, live);

		transactions.executeWithoutResult(status -> {
			planner.on(requested(RequestId.random(), Set.of(DemoUsers.APPROVER_LEVEL_4), new Quorum(1, 1, false, false), true,
					"Bakım duyurusu"));
			status.setRollbackOnly();
		});

		verifyNoInteractions(live);
	}

	@Test
	void nobodyIsToldOfAMessageThatWasThereAlready() {
		LiveUpdates live = mock(LiveUpdates.class);
		// the repository says the message was there: the event is handed over again
		MessagePlanner planner = plannerThatWrites(true, false, live);

		transactions.executeWithoutResult(status -> planner.on(requested(RequestId.random(),
				Set.of(DemoUsers.APPROVER_LEVEL_4), new Quorum(1, 1, false, false), true, "Bakım duyurusu")));

		verifyNoInteractions(live);
	}

	@Test
	void nobodyIsToldWithoutTheDemoDataSinceThereAreNoTestBoxes() {
		LiveUpdates live = mock(LiveUpdates.class);
		// the e-mail has a sender, so its message is written, and nobody has a box to find it in
		MessagePlanner planner = plannerThatWrites(false, true, live);

		transactions.executeWithoutResult(status -> planner.on(requested(RequestId.random(),
				Set.of(DemoUsers.APPROVER_LEVEL_4), new Quorum(1, 1, false, false), true, "Bakım duyurusu")));

		verifyNoInteractions(live);
	}

	@Test
	void theAdminsWhoGotAnAlertAreToldToo() {
		LiveUpdates live = mock(LiveUpdates.class);
		MessagePlanner planner = plannerThatWrites(true, true, live);

		transactions.executeWithoutResult(status -> planner.on(requested(RequestId.random(), Set.of(),
				new Quorum(0, 1, false, false), false, "Toplu duyuru")));

		// nobody was eligible, so only the admins have a message, and each is told once
		Set<UUID> admins = activeAdmins();
		assertThat(admins).contains(DemoUsers.ADMIN);
		for (UUID admin : admins) {
			verify(live).toUser(new UserId(admin), "inbox", new InboxChanged());
		}
		verifyNoMoreInteractions(live);
	}

	@Test
	void theOtherAdminsAreToldOfTheAlertOfAChangeOnceItIsCommitted() {
		Added second = addAdmin("Canlı Yöneticisi");
		try {
			LiveUpdates live = mock(LiveUpdates.class);
			MessagePlanner planner = plannerThatWrites(true, true, live);
			AdminChange reset = change(AuditAction.CODE_RESET, "user", UUID.randomUUID().toString(), "Telefonu Giden");

			transactions.executeWithoutResult(status -> {
				planner.on(reset);

				verifyNoInteractions(live);
			});

			// every open admin but the one who made it had an e-mail and a text, and is told once
			Set<UUID> others = activeAdmins();
			others.remove(DemoUsers.ADMIN);
			assertThat(others).contains(second.uuid());
			for (UUID admin : others) {
				verify(live).toUser(new UserId(admin), "inbox", new InboxChanged());
			}
			verifyNoMoreInteractions(live);
		}
		finally {
			closeUser(second);
		}
	}

	/**
	 * A planner that writes nothing to the table: its repository takes every message as new, or as there already, and
	 * the demo data is on or off. With the demo data off, the e-mail has a sender, so that a message is kept.
	 */
	private MessagePlanner plannerThatWrites(boolean demoData, boolean isNew, LiveUpdates live) {
		MessageRepository written = mock(MessageRepository.class);
		when(written.addIfNew(any())).thenReturn(isNew);
		Channels channels = new Channels(demoData, "mail.test",
				new StaticListableBeanFactory().getBeanProvider(SmsSender.class));
		return new MessagePlanner(written, contacts, users, channels, mock(ApprovalService.class), Clock.systemUTC(),
				live);
	}

	// What drives the flows

	/** Hands the planner the event as its listener would receive it, without the async hop. */
	private void handOver(ApprovalRequested event) {
		MessagePlanner direct = AopTestUtils.getTargetObject(planner);
		transactions.executeWithoutResult(status -> direct.on(event));
	}

	/** Hands the planner an admin's change as its listener would receive it, without the async hop. */
	private void handOver(AdminChange event) {
		MessagePlanner direct = AopTestUtils.getTargetObject(planner);
		transactions.executeWithoutResult(status -> direct.on(event));
	}

	/** A change the demo admin made, with nothing before and after, as the module that made it publishes it. */
	private static AdminChange change(AuditAction action, String type, String id, String name) {
		return new AdminChange(DemoUsers.ADMIN, action, new Target(type, id, name), List.of(), Instant.now());
	}

	/** A name no other test gives, which the alerts of a change are found by. */
	private static String unique(String words) {
		return words + " " + UUID.randomUUID().toString().substring(0, 8);
	}

	/** A message of approver4 for a new request, as the planner writes one. */
	private static Message message(RequestId id, Instant now) {
		return new Message(id.value() + "/NEW_REQUEST", MessageKind.NEW_REQUEST, Channel.EMAIL,
				DemoUsers.APPROVER_LEVEL_4, "Mert Kaya", "approver4@example.com", id.value(), "announcement",
				"Bakım duyurusu", now.plus(Duration.ofMinutes(30)), now, Delivery.WAITING,
				now.plus(Duration.ofMinutes(30)));
	}

	/** Puts an order for 60,000 TL behind the gate, at level 3, as the demo trader. Returns its request. */
	private RequestId placeOrder() {
		MvcTestResult placed = demo.as("trader", mvc.post().uri("/api/orders").contentType(MediaType.APPLICATION_JSON)
			.content(LEVEL_3_ORDER));
		String orderId = read(placed, "$.id");
		return new RequestId(UUID.fromString(read(demo.as("admin", mvc.get().uri("/api/orders/{id}", orderId)),
				"$.approvalRequestId")));
	}

	/** Puts an announcement for the demo requester behind the gate at {@code level}, as the demo system. */
	private RequestId announce(int level) {
		String request = "{\"id\":\"planner-" + UUID.randomUUID() + "\",\"level\":" + level
				+ ",\"requestedBy\":\"requester\",\"title\":\"Bakım duyurusu\"}";
		MvcTestResult sent = mvc.post().uri("/api/requests")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + ANNOUNCEMENTS_KEY)
			.contentType(MediaType.APPLICATION_JSON)
			.content(request)
			.exchange();
		return new RequestId(UUID.fromString(read(sent, "$.requestId")));
	}

	private void bypassAsAdmin(RequestId id) {
		String code = DemoCodes.current(demo, "admin");
		MvcTestResult bypassed = demo.as("admin", mvc.post().uri("/api/approvals/{id}/bypass", id.value())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"reason\":\"Bakım penceresi\",\"code\":\"" + code + "\"}"));
		assertThat(bypassed).hasStatus(204);
	}

	/**
	 * Publishes the reminder the job would, in a transaction, so that it is heard after the commit as the engine's are.
	 */
	private void remind(ApprovalView request, Reminder reminder, boolean smsEnabled, UUID... awaiting) {
		ApprovalReminderDue event = new ApprovalReminderDue(new RequestId(request.id()), request.subject(), reminder,
				Set.of(awaiting).stream().map(UserId::new).collect(Collectors.toSet()), smsEnabled, request.deadline(),
				Instant.now());
		transactions.executeWithoutResult(status -> events.publishEvent(event));
	}

	/** A request opened as the engine publishes it, for what no demo can make. */
	private static ApprovalRequested requested(RequestId id, Set<UUID> eligible, Quorum quorum, boolean smsEnabled,
			String title) {
		Instant now = Instant.now();
		ApprovalPolicy policy = new ApprovalPolicy(new QuorumRule.Count(2), Duration.ofMinutes(30), false, smsEnabled);
		return new ApprovalRequested(id, SubjectRef.of("price-change", "planner-" + id.value()), 3,
				new UserId(DemoUsers.REQUESTER), eligible.stream().map(UserId::new).collect(Collectors.toSet()), quorum,
				policy, now.plus(Duration.ofMinutes(30)), now, title, List.of());
	}

	/** A user an admin added: their id, and the username, which their e-mail address is made of. */
	record Added(String id, String username) {

		UUID uuid() {
			return UUID.fromString(id);
		}

		String email() {
			return username + "@example.com";
		}
	}

	/** Adds an admin who logs in at once. The caller closes them. */
	private Added addAdmin(String displayName) {
		return addUser("ADMIN", null, displayName);
	}

	private Added addUser(String role, Integer level, String displayName) {
		String username = "planner-" + UUID.randomUUID().toString().substring(0, 8);
		MvcTestResult added = demo.withCode("admin", mvc.post().uri("/api/admin/users")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"displayName\":\"" + displayName + "\",\"username\":\"" + username + "\",\"email\":\"" + username
					+ "@example.com\",\"phoneNumber\":\"" + PHONE + "\",\"role\":\"" + role + "\",\"approvalLevel\":"
					+ level + "}"));
		assertThat(added).hasStatus(201);
		return new Added(read(added, "$.user.id"), username);
	}

	/** Gives a user the details an admin's change gives, as the admin does: it takes no code. */
	private MvcTestResult changeUser(Added user, String displayName, String email, String phone, Integer level) {
		return demo.as("admin", mvc.put().uri("/api/admin/users/{id}", user.id())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"displayName\":\"" + displayName + "\",\"email\":\"" + email + "\",\"phoneNumber\":\"" + phone
					+ "\",\"approvalLevel\":" + level + "}"));
	}

	/** One admin, or one approver, more than a test needs is one too many for the database it shares. */
	private void closeUser(Added user) {
		assertThat(demo.as("admin", mvc.post().uri("/api/admin/users/{id}/close", user.id()))).hasStatus(204);
	}

	private Set<UUID> activeAdmins() {
		return jdbc.queryForList("SELECT id FROM app_user WHERE role = 'ADMIN' AND active", UUID.class)
			.stream()
			.collect(Collectors.toCollection(HashSet::new));
	}

	// What reads the table

	private List<Row> rows(RequestId id) {
		return jdbc.query("SELECT * FROM notification_message WHERE request_id = ? ORDER BY recipient_name, channel", ROW,
				id.value());
	}

	private List<Row> rows(RequestId id, String kind) {
		return rows(id).stream().filter(row -> row.kind().equals(kind)).toList();
	}

	/** The rows of the request, once the planner has written them: it writes all of a request's at once. */
	private List<Row> awaitRows(RequestId id) {
		await().atMost(Duration.ofSeconds(10)).until(() -> !rows(id).isEmpty());
		return rows(id);
	}

	private List<Row> awaitRows(RequestId id, String kind) {
		await().atMost(Duration.ofSeconds(10)).until(() -> !rows(id, kind).isEmpty());
		return rows(id, kind);
	}

	/** The alerts of the changes made to what is called {@code targetName}. */
	private List<Row> alerts(String targetName) {
		return jdbc.query("""
				SELECT * FROM notification_message WHERE kind = 'ADMIN_ACTION' AND target_name = ?
				ORDER BY recipient_name, channel""", ROW, targetName);
	}

	/**
	 * The alerts of admins' changes that {@code recipient}, an admin the test added, got, but the one of their own
	 * addition: those of the changes the test made.
	 */
	private List<Row> alertsTo(UUID recipient) {
		return jdbc.query("""
				SELECT * FROM notification_message WHERE kind = 'ADMIN_ACTION' AND recipient_id = ?
					AND NOT (action = 'USER_ADDED' AND target_name = recipient_name)
				ORDER BY action, channel""", ROW, recipient);
	}

	/** The alerts of a change that the test handed over, found by its event, whose moment is its own. */
	private List<Row> alertsOf(AdminChange change) {
		return jdbc.query("""
				SELECT * FROM notification_message WHERE kind = 'ADMIN_ACTION' AND event_key LIKE ?
				ORDER BY recipient_name, channel""", ROW, "%/" + change.target().id() + "/" + change.occurredAt() + "%");
	}

	/** The alerts of the changes of the details of the user who is called {@code name}. */
	private List<Row> changed(String name) {
		return alerts(name).stream().filter(row -> row.action().equals("USER_CHANGED")).toList();
	}

	/** The alerts of the change, once the planner has written them: it writes all of a change's at once. */
	private List<Row> awaitAlerts(String targetName) {
		await().atMost(Duration.ofSeconds(10)).until(() -> !alerts(targetName).isEmpty());
		return alerts(targetName);
	}

	private static Row rowOf(List<Row> rows, UUID recipient, String channel) {
		return rows.stream()
			.filter(row -> row.recipientId().equals(recipient) && row.channel().equals(channel))
			.findFirst()
			.orElseThrow(() -> new AssertionError("no " + channel + " message for " + recipient + " in " + rows));
	}

	private static Row row(ResultSet rs, int rowNumber) throws SQLException {
		return new Row(rs.getObject("id", UUID.class), rs.getString("event_key"), rs.getString("kind"),
				rs.getString("channel"), rs.getObject("recipient_id", UUID.class), rs.getString("recipient_name"),
				rs.getString("address"), rs.getObject("request_id", UUID.class), rs.getString("request_type"),
				rs.getString("request_title"), instant(rs, "deadline"), instant(rs, "created_at"),
				rs.getString("delivery"), rs.getInt("attempts"), instant(rs, "next_attempt_at"),
				instant(rs, "give_up_at"), rs.getString("actor_name"), rs.getString("action"), rs.getString("target_type"),
				rs.getString("target_name"));
	}

	private static Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime time = rs.getObject(column, OffsetDateTime.class);
		return time == null ? null : time.toInstant();
	}

	/** What the engine published, as another module hears it. */
	@TestConfiguration(proxyBeanMethods = false)
	static class Heard {

		private final Map<RequestId, ApprovalRequested> requested = new ConcurrentHashMap<>();

		@EventListener
		void on(ApprovalRequested event) {
			requested.put(event.requestId(), event);
		}

		ApprovalRequested requested(RequestId id) {
			return requested.get(id);
		}
	}
}

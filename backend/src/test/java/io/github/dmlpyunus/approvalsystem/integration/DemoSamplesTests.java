package io.github.dmlpyunus.approvalsystem.integration;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static io.github.dmlpyunus.approvalsystem.LockWaits.awaitAWaiterBehindThisTransaction;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalStatus;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalView;
import io.github.dmlpyunus.approvalsystem.approval.Detail;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.task.TaskDecorator;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The sample requests of the demo systems: sent when the application starts and when an approver or an admin logs in,
 * by each system that has none pending, and when the admin asks for one.
 * <p>
 * The database is shared with the other tests, and this context sends samples when it starts. So before and after each
 * test, once what this context runs on threads of its own is done, every pending request of the two demo systems is
 * cancelled, those of the start included, and the other tests find none. Other tests send under the demo systems too,
 * so how many each has sent is read, never assumed.
 */
@SpringBootTest(properties = "app.demo.sample-requests.enabled=true")
@AutoConfigureMockMvc
@Import({ TestcontainersConfiguration.class, DemoSamplesTests.Tasks.class })
class DemoSamplesTests {

	/** What the requests of the two demo systems are filed under. */
	static final List<String> DEMO_CODES = List.of("announcement", "price-change");

	@Autowired MockMvcTester mvc;
	@Autowired DemoSampleSender sender;
	@Autowired ApprovalService approvals;
	@Autowired JdbcTemplate jdbc;
	@Autowired TransactionTemplate transactions;
	@Autowired Tasks tasks;

	@BeforeEach
	void startWithNothingPending() {
		cancelEveryPendingSample();
	}

	@AfterEach
	void leaveNothingPending() {
		cancelEveryPendingSample();
	}

	@Test
	void startupSendsOneSampleForEachSystemWithNothingPending() {
		makeTheFirstAnnouncementNext();

		assertThat(sender.topUp()).hasSize(2);

		ApprovalView announcement = onlyPending("announcement");
		assertThat(announcement.level()).isEqualTo(5);
		assertThat(announcement.requesterId()).isEqualTo(DemoUsers.REQUESTER);
		assertThat(announcement.title()).isEqualTo("Planlı bakım duyurusu");
		assertThat(announcement.details()).containsExactly(new Detail("Alıcı sayısı", "1.200.000"),
				new Detail("Kanal", "Uygulama bildirimi"), new Detail("Gönderim", "Onaylanınca"),
				new Detail("Metin",
						"Bu gece 02:00–04:00 arasında planlı bakım nedeniyle uygulamamıza erişilemeyecektir."));
		ApprovalView priceChange = onlyPending("price-change");
		assertThat(priceChange.level()).isEqualTo(3);
		assertThat(priceChange.requesterId()).isEqualTo(DemoUsers.REQUESTER_2);
		assertThat(priceChange.title()).isIn("Hafta sonu kampanyası", "Sezon sonu indirimi");
		assertThat(priceChange.details()).extracting(Detail::label)
			.containsExactly("İndirim", "Ürün sayısı", "Kategori", "Başlangıç", "Süre");

		// Each has one pending now, so nothing more is sent
		long announcements = sent(DemoSystems.ANNOUNCEMENTS);
		long priceChanges = sent(DemoSystems.PRICE_CHANGES);
		assertThat(sender.topUp()).isEmpty();
		assertThat(sent(DemoSystems.ANNOUNCEMENTS)).isEqualTo(announcements);
		assertThat(sent(DemoSystems.PRICE_CHANGES)).isEqualTo(priceChanges);
	}

	@Test
	void anApproverOrAdminLoginTopsUpAndATraderOrRequesterLoginDoesNot() {
		for (String username : List.of("trader", "requester")) {
			assertThat(login(username)).hasStatusOk();
			tasks.awaitDone();
			assertThat(pendingSamples()).as("after %s logged in", username).isEmpty();
		}
		for (String username : List.of("approver2", "admin")) {
			assertThat(login(username)).hasStatusOk();
			await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(pendingSamples())
				.as("after %s logged in", username)
				.extracting(request -> request.subject().type())
				.containsExactlyInAnyOrderElementsOf(DEMO_CODES));
			cancelEveryPendingSample();
		}
	}

	/**
	 * Two approvers log in at the same moment, and the samples of both logins find nothing pending. A request of another
	 * kind keeps the audit trail while both are on their way, so that both have read how many the announcement system
	 * has sent, found none of its requests pending, and wait to open the same sample. One opens it, and the other finds
	 * it; the price changes then race as they come.
	 */
	@Test
	void concurrentLoginsSendOneSamplePerSystem() throws Exception {
		long announcements = sent(DemoSystems.ANNOUNCEMENTS);
		long priceChanges = sent(DemoSystems.PRICE_CHANGES);

		List<SystemRequestView> opened = new ArrayList<>();
		try (ExecutorService logins = Executors.newFixedThreadPool(2)) {
			List<Future<List<SystemRequestView>>> topUps = new ArrayList<>();
			transactions.executeWithoutResult(held -> {
				approvals.submit(SubjectRef.of("demo-samples-test", UUID.randomUUID().toString()), 1,
						new UserId(DemoUsers.REQUESTER), "Bekletilen talep");
				topUps.add(logins.submit(sender::topUp));
				topUps.add(logins.submit(sender::topUp));
				await().atMost(Duration.ofSeconds(15)).until(() -> jdbc.queryForObject(
						"SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted",
						Integer.class) >= 2);
				// The request that held them back leaves no trace
				held.setRollbackOnly();
			});
			for (Future<List<SystemRequestView>> topUp : topUps) {
				opened.addAll(topUp.get(30, TimeUnit.SECONDS));
			}
		}

		assertThat(sent(DemoSystems.ANNOUNCEMENTS)).isEqualTo(announcements + 1);
		assertThat(sent(DemoSystems.PRICE_CHANGES)).isEqualTo(priceChanges + 1);
		// Each sample was opened by one of the two, and found by the other
		assertThat(opened).hasSize(2);
		assertThat(pending("announcement")).hasSize(1);
		assertThat(pending("price-change")).hasSize(1);
	}

	@Test
	void aClosedRequesterOrSystemIsSkipped() {
		// Ayşe Şahin, whom the announcements are for
		userActive(DemoUsers.REQUESTER, false);
		try {
			assertThat(sender.topUp()).hasSize(1);
			assertThat(pending("announcement")).isEmpty();
			assertThat(pending("price-change")).hasSize(1);
			assertThat(typeOf(sender.sendNext())).isEqualTo("price-change");

			systemActive(DemoSystems.PRICE_CHANGES, false);
			assertThatThrownBy(sender::sendNext).isInstanceOf(NoSampleToSend.class);
			// The button says so
			MvcTestResult refused = press(token("admin"));
			assertThat(refused).hasStatus(HttpStatus.CONFLICT);
			assertThat(refused).bodyJson().extractingPath("$.status").isEqualTo(409);
		}
		finally {
			// What the admin's login set off is done before the two are open again
			tasks.awaitDone();
			systemActive(DemoSystems.PRICE_CHANGES, true);
			userActive(DemoUsers.REQUESTER, true);
		}
	}

	/**
	 * The samples read the demo systems first. With those locked, the samples of a login wait, and the login must not:
	 * it answers while they wait, and they go on once the lock is let go, to find nobody to send them for.
	 */
	@Test
	void aLoginNeverWaitsForOrFailsOnTheSamples() {
		userActive(DemoUsers.REQUESTER, false);
		userActive(DemoUsers.REQUESTER_2, false);
		try (ExecutorService caller = Executors.newSingleThreadExecutor()) {
			MvcTestResult login = transactions.execute(held -> {
				jdbc.execute("LOCK TABLE connected_system IN ACCESS EXCLUSIVE MODE");
				MvcTestResult answer = within(caller.submit(() -> login("approver5")));
				awaitAWaiterBehindThisTransaction(jdbc);
				return answer;
			});

			assertThat(login).hasStatusOk();
			assertThat(read(login, "$.user.username")).isEqualTo("approver5");
			tasks.awaitDone();
			assertThat(pendingSamples()).isEmpty();
		}
		finally {
			tasks.awaitDone();
			userActive(DemoUsers.REQUESTER_2, true);
			userActive(DemoUsers.REQUESTER, true);
		}
	}

	@Test
	void theButtonSendsTheNextSample() {
		String admin = token("admin");
		// The samples of the login are sent before the button is pressed
		tasks.awaitDone();
		// Other tests send under the demo systems too: the system that has sent fewer sends, until both have sent as many
		for (int press = 0; press < 1000 && sent(DemoSystems.ANNOUNCEMENTS) != sent(DemoSystems.PRICE_CHANGES);
				press++) {
			UUID fewer = sent(DemoSystems.ANNOUNCEMENTS) < sent(DemoSystems.PRICE_CHANGES) ? DemoSystems.ANNOUNCEMENTS
					: DemoSystems.PRICE_CHANGES;
			long before = sent(fewer);
			sender.sendNext();
			assertThat(sent(fewer)).isEqualTo(before + 1);
		}
		assertThat(sent(DemoSystems.ANNOUNCEMENTS)).isEqualTo(sent(DemoSystems.PRICE_CHANGES));

		List<String> systems = new ArrayList<>();
		for (int press = 0; press < 3; press++) {
			MvcTestResult sample = press(admin);
			assertThat(sample).hasStatus(HttpStatus.CREATED);
			ApprovalView request = approvals.view(new RequestId(UUID.fromString(read(sample, "$.requestId"))));
			assertThat(read(sample, "$.title")).isEqualTo(request.title());
			assertThat(request.status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
			systems.add(read(sample, "$.system") + "/" + request.subject().type());
		}
		// Announcements first where the two have sent as many
		assertThat(systems).containsExactly("Duyuru sistemi/announcement", "Online mağaza/price-change",
				"Duyuru sistemi/announcement");

		assertThat(press(token("approver5"))).hasStatus(HttpStatus.FORBIDDEN);
	}

	/**
	 * The announcement system may be anywhere in its list, as other tests send under it: its samples are sent and
	 * withdrawn until the next one is its first, as on a database where the demo has just started.
	 */
	private void makeTheFirstAnnouncementNext() {
		int size = DemoSamples.ANNOUNCEMENTS.samples().size();
		for (int round = 0; round < size && sent(DemoSystems.ANNOUNCEMENTS) % size != 0; round++) {
			sender.topUp();
			cancelEveryPendingSample();
		}
		assertThat(sent(DemoSystems.ANNOUNCEMENTS) % size).isZero();
	}

	/** Once what this context runs on threads of its own is done, so that no sample comes after. */
	private void cancelEveryPendingSample() {
		tasks.awaitDone();
		pendingSamples().forEach(request -> approvals.cancel(new RequestId(request.id()),
				new UserId(request.requesterId())));
	}

	private List<ApprovalView> pendingSamples() {
		return approvals.withStatus(ApprovalStatus.PENDING_APPROVAL).stream()
			.filter(request -> DEMO_CODES.contains(request.subject().type()))
			.toList();
	}

	private List<ApprovalView> pending(String code) {
		return pendingSamples().stream().filter(request -> request.subject().type().equals(code)).toList();
	}

	private ApprovalView onlyPending(String code) {
		List<ApprovalView> pending = pending(code);
		assertThat(pending).as("pending under %s", code).hasSize(1);
		return pending.getFirst();
	}

	private String typeOf(SystemRequestView sent) {
		return approvals.view(new RequestId(sent.requestId())).subject().type();
	}

	/** Every request the system has sent, whatever became of it. */
	private long sent(UUID system) {
		return jdbc.queryForObject("SELECT count(*) FROM system_request WHERE system_id = ?", Long.class, system);
	}

	/** The demo users and systems cannot be closed through the API while the demo data is on. */
	private void userActive(UUID user, boolean active) {
		jdbc.update("UPDATE app_user SET active = ? WHERE id = ?", active, user);
	}

	private void systemActive(UUID system, boolean active) {
		jdbc.update("UPDATE connected_system SET active = ? WHERE id = ?", active, system);
	}

	private MvcTestResult login(String username) {
		return mvc.post().uri("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"username\":\"" + username + "\",\"password\":\"" + DemoUsers.PASSWORD + "\"}").exchange();
	}

	private String token(String username) {
		MvcTestResult login = login(username);
		assertThat(login).hasStatusOk();
		return read(login, "$.accessToken");
	}

	private MvcTestResult press(String token) {
		return mvc.post().uri("/api/admin/sample-requests").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.exchange();
	}

	/** The answer of a login, which comes within moments. */
	private static MvcTestResult within(Future<MvcTestResult> login) {
		try {
			return login.get(15, TimeUnit.SECONDS);
		}
		catch (Exception e) {
			throw new AssertionError("The login did not answer while its samples waited", e);
		}
	}

	/**
	 * Counts the tasks this context hands to threads of its own, from the moment one is handed over until it ends: the
	 * samples of a login, and what the requests they open set off. With none running, they are done.
	 */
	static class Tasks implements TaskDecorator {

		private final AtomicInteger running = new AtomicInteger();

		@Override
		public Runnable decorate(Runnable task) {
			running.incrementAndGet();
			return () -> {
				try {
					task.run();
				}
				finally {
					running.decrementAndGet();
				}
			};
		}

		void awaitDone() {
			await().atMost(Duration.ofSeconds(30)).until(() -> running.get() == 0);
		}
	}
}

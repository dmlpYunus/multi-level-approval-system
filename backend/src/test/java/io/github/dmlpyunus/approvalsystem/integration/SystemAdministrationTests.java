package io.github.dmlpyunus.approvalsystem.integration;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static io.github.dmlpyunus.approvalsystem.LockWaits.awaitAWaiterBehindThisTransaction;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import io.github.dmlpyunus.approvalsystem.DemoCodes;
import io.github.dmlpyunus.approvalsystem.DemoLogin;
import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import io.github.dmlpyunus.approvalsystem.integration.SystemAdministration.AddedSystem;
import io.github.dmlpyunus.approvalsystem.integration.SystemAdministration.RenewedKey;
import io.github.dmlpyunus.approvalsystem.integration.WebhookReceiver.Call;
import io.github.dmlpyunus.approvalsystem.secrets.SecretCipher;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.text.Collator;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Admins connect, change, renew the key of, close and reopen the systems that send requests, through the API, and the
 * audit trail keeps what they did. The demo data is on, so the two systems of the demo itself stay as shipped, and
 * every test that changes, renews, closes or opens a system does it to one it added. The database is shared with the
 * other tests: every system a test adds has a code of its own, and nothing is assumed of the systems there already
 * are, except the demo ones. The admin connects a system and renews a key with the code the demo shows them, which
 * both ask for.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SystemAdministrationTests {

	static final String ADMIN_SYSTEMS = "/api/admin/systems";

	static final String WEBHOOK = "https://shop.example.com/hooks/approval";

	/** What is no address for a webhook: not absolute, not http or https, no host, or not an address at all. */
	static final List<String> NOT_ADDRESSES = List.of("/hooks/approval", "example.com/hooks", "//example.com/hook",
			"ftp://example.com/hook", "mailto:ops@example.com", "file:///etc/hosts", "http:foo", "https:///hooks",
			"http:/hooks", "", "not an address");

	/** The order of the list: by name, as a Turkish reader has the alphabet. */
	static final Collator TURKISH = Collator.getInstance(Locale.forLanguageTag("tr"));

	/** Where Hibernate logs a statement that the database refused: the loser of a race for a code is one. */
	static final String HIBERNATE_JDBC_ERRORS = "org.hibernate.orm.jdbc.error";

	@Autowired MockMvcTester mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired SecretCipher cipher;
	@Autowired SystemAdministration administration;
	@Autowired ConnectedSystemRepository repository;
	@Autowired PausedAdminChanges pause;
	@Autowired TransactionTemplate transactions;
	DemoLogin demo;

	@BeforeEach
	void setUp() {
		demo = new DemoLogin(mvc);
	}

	@AfterEach
	void nothingWaits() {
		pause.disarm();
	}

	// Connecting

	@Test
	void anAdminConnectsASystemAndSeesTheKeyOnce() throws IOException {
		String code = unique("connected");
		Instant before = Instant.now();
		// the webhook of the system is a receiver of the test: its requests are really delivered
		try (WebhookReceiver receiver = WebhookReceiver.answering(204)) {
			String webhook = receiver.url().toString();

			MvcTestResult added = add("admin", system("Online mağaza " + code, "Fiyat değişikliği", code, webhook));

			assertThat(added).hasStatus(HttpStatus.CREATED);
			// the key and the secret are in this answer alone: nothing may keep a copy of it
			assertThat(added.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
			assertThat(added).bodyJson().extractingPath("$").asMap().containsOnlyKeys("system", "key", "webhookSecret");
			String key = read(added, "$.key");
			String secret = read(added, "$.webhookSecret");
			assertThat(key).startsWith("mlas_");
			assertThat(secret).startsWith("whsec_");
			assertThat(added).bodyJson().extractingPath("$.system").asMap()
				.containsOnlyKeys("id", "name", "requestTypeTr", "requestTypeEn", "code", "webhookUrl", "active",
						"createdAt", "demo")
				.containsEntry("name", "Online mağaza " + code)
				.containsEntry("requestTypeTr", "Fiyat değişikliği")
				.containsEntry("code", code)
				.containsEntry("webhookUrl", webhook)
				.containsEntry("active", true);
			String id = read(added, "$.system.id");
			assertThat(Instant.parse(read(added, "$.system.createdAt"))).isBetween(before.minusSeconds(1),
					Instant.now().plusSeconds(1));

			// the key opens a request, filed under the code of the new system
			MvcTestResult sent = send(key, requestBody("first-" + code, 0, "Fiyat değişikliği"));
			assertThat(sent).hasStatus(HttpStatus.CREATED);
			assertThat(jdbc.queryForObject("SELECT subject_type FROM approval_request WHERE id = ?::uuid", String.class,
					read(sent, "$.requestId"))).isEqualTo(code);
			// and how it ended is delivered to the webhook, signed with the secret that the admin was shown
			await().atMost(Duration.ofSeconds(30)).until(() -> receiver.calls().size() == 1);
			Call call = receiver.calls().getFirst();
			assertThat(call.id()).isEqualTo(read(sent, "$.requestId"));
			assertThat(call.signature())
				.isEqualTo(WebhookSignature.sign(secret, call.id(), Long.parseLong(call.timestamp()), call.body()));

			// the database keeps the hash of the key and the secret sealed, and nothing else of either
			var row = jdbc.queryForMap("SELECT key_hash, webhook_secret FROM connected_system WHERE id = ?::uuid", id);
			assertThat(row.get("key_hash")).isEqualTo(SystemKey.hash(key));
			assertThat(cipher.decrypt((String) row.get("webhook_secret"))).isEqualTo(secret);

			// the list shows the system, and neither the key nor the secret, nor anything of them
			MvcTestResult list = demo.as("admin", mvc.get().uri(ADMIN_SYSTEMS));
			assertThat(list).hasStatusOk();
			assertThat(list).bodyJson().extractingPath("$[?(@.id == '" + id + "')]").asArray().singleElement()
				.asInstanceOf(InstanceOfAssertFactories.MAP)
				.containsOnlyKeys("id", "name", "requestTypeTr", "requestTypeEn", "code", "webhookUrl", "active",
						"createdAt", "demo")
				.containsEntry("code", code)
				.containsEntry("webhookUrl", webhook)
				.containsEntry("active", true);
			assertThat(list).bodyText().doesNotContain(key, secret, SystemKey.hash(key), "mlas_", "whsec_");

			// the trail: who, what, and the four values the system began with, after only; never a key, a hash or a
			// secret
			List<Map<String, Object>> trail = trailOf(id);
			assertThat(trail).hasSize(1);
			Map<String, Object> entry = trail.getFirst();
			assertThat(entry).containsEntry("action", "SYSTEM_ADDED")
				.containsEntry("actorId", "00000000-0000-0000-0000-000000000099")
				.containsEntry("title", "Online mağaza " + code)
				.containsEntry("requestId", null);
			assertThat(changesOf(entry)).containsExactly("name: null -> Online mağaza " + code,
					"requestTypeTr: null -> Fiyat değişikliği", "code: null -> " + code,
					"webhookUrl: null -> " + webhook);
			assertThat(entry.toString()).doesNotContain(key, secret, SystemKey.hash(key), "mlas_", "whsec_");
		}
	}

	/**
	 * A stolen password alone does not connect a system: connecting one asks for the admin's one-time code, in the
	 * X-One-Time-Code header. No code, or a blank one, is no attempt and is not counted; a wrong one is. A right code
	 * is used up, and the same code again is told as used.
	 */
	@Test
	void aSystemIsConnectedOnlyWithTheAdminsCode() {
		DemoCodes.forget("admin");
		try {
			String adminCode = DemoCodes.current(demo, "admin");
			long count = jdbc.queryForObject("SELECT count(*) FROM connected_system", Long.class);
			long end = endOfTrail();

			DemoCodes.assertRefusedFor(addWith(null, system("Name", "Talep", unique("no-code"), null)), "CODE_REFUSED");
			DemoCodes.assertRefusedFor(addWith(" ", system("Name", "Talep", unique("no-code"), null)), "CODE_REFUSED");
			assertThat(DemoCodes.stateOf("admin")).containsEntry("failures", 0).containsEntry("last_step", null);
			DemoCodes.assertRefusedFor(addWith(DemoCodes.wrongLike(adminCode), system("Name", "Talep",
					unique("wrong-code"), null)), "CODE_REFUSED");
			assertThat(DemoCodes.stateOf("admin")).containsEntry("failures", 1);

			// nothing was connected, and nothing was recorded
			assertThat(jdbc.queryForObject("SELECT count(*) FROM connected_system", Long.class)).isEqualTo(count);
			assertThat(endOfTrail()).isEqualTo(end);

			assertThat(addWith(adminCode, system("Name", "Talep", unique("with-code"), null)))
				.hasStatus(HttpStatus.CREATED);
			// the code counted once
			DemoCodes.assertRefusedFor(addWith(adminCode, system("Name", "Talep", unique("again"), null)), "CODE_USED");
			assertThat(jdbc.queryForObject("SELECT count(*) FROM connected_system", Long.class)).isEqualTo(count + 1);
			assertThat(endOfTrail()).isEqualTo(end + 1);
		}
		finally {
			DemoCodes.forget("admin");
		}
	}

	/**
	 * A stolen password alone does not give a system a key of the thief's: renewing one asks for the admin's one-time
	 * code, as connecting a system does. The key the system had works until a renewal is made.
	 */
	@Test
	void aKeyIsRenewedOnlyWithTheAdminsCode() {
		String code = unique("rekeyed");
		MvcTestResult added = add("admin", system("Rekeyed " + code, "Talep", code, null));
		String id = read(added, "$.system.id");
		String key = read(added, "$.key");
		DemoCodes.forget("admin");
		try {
			String adminCode = DemoCodes.current(demo, "admin");
			long end = endOfTrail();

			DemoCodes.assertRefusedFor(renewWith(null, id), "CODE_REFUSED");
			DemoCodes.assertRefusedFor(renewWith(" ", id), "CODE_REFUSED");
			assertThat(DemoCodes.stateOf("admin")).containsEntry("failures", 0).containsEntry("last_step", null);
			DemoCodes.assertRefusedFor(renewWith(DemoCodes.wrongLike(adminCode), id), "CODE_REFUSED");
			assertThat(DemoCodes.stateOf("admin")).containsEntry("failures", 1);

			// the key is the one it was, and nothing was recorded
			assertTheKeyWorks(key);
			assertThat(endOfTrail()).isEqualTo(end);

			MvcTestResult renewed = renewWith(adminCode, id);
			assertThat(renewed).hasStatusOk();
			String newKey = read(renewed, "$.key");
			assertTheKeyIsRefused(key);
			// the code counted once
			DemoCodes.assertRefusedFor(renewWith(adminCode, id), "CODE_USED");
			assertTheKeyWorks(newKey);
			assertThat(endOfTrail()).isEqualTo(end + 1);
		}
		finally {
			DemoCodes.forget("admin");
		}
	}

	/**
	 * Opening a closed system again brings back the key it had, so a stolen password alone does not do it: it asks for
	 * the admin's one-time code, as renewing a key does. The system stays closed, and its key refused, until a code is
	 * accepted.
	 */
	@Test
	void aClosedSystemIsOpenedAgainOnlyWithTheAdminsCode() {
		String code = unique("reopened");
		MvcTestResult added = add("admin", system("Reopened " + code, "Talep", code, null));
		String id = read(added, "$.system.id");
		String key = read(added, "$.key");
		assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
		DemoCodes.forget("admin");
		try {
			String adminCode = DemoCodes.current(demo, "admin");
			long end = endOfTrail();

			DemoCodes.assertRefusedFor(reopenWith(null, id), "CODE_REFUSED");
			DemoCodes.assertRefusedFor(reopenWith(" ", id), "CODE_REFUSED");
			assertThat(DemoCodes.stateOf("admin")).containsEntry("failures", 0).containsEntry("last_step", null);
			DemoCodes.assertRefusedFor(reopenWith(DemoCodes.wrongLike(adminCode), id), "CODE_REFUSED");
			assertThat(DemoCodes.stateOf("admin")).containsEntry("failures", 1);

			// the system is closed still, its key is refused, and nothing was recorded
			assertTheKeyIsRefused(key);
			assertThat(endOfTrail()).isEqualTo(end);

			assertThat(reopenWith(adminCode, id)).hasStatus(HttpStatus.NO_CONTENT);
			assertTheKeyWorks(key);
			assertThat(trailOf(id).getFirst()).containsEntry("action", "SYSTEM_REOPENED");
			// the code counted once
			assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
			DemoCodes.assertRefusedFor(reopenWith(adminCode, id), "CODE_USED");
			assertTheKeyIsRefused(key);
			assertThat(endOfTrail()).isEqualTo(end + 2);
		}
		finally {
			DemoCodes.forget("admin");
		}
	}

	/**
	 * A system that cannot be connected, a key that cannot be renewed and a system that cannot be opened again are
	 * refused for that before the code is looked at, and a system that is open already is left as it is without it: a
	 * right code is not used up, and a wrong one is not counted.
	 */
	@Test
	void whatCannotBeDoneTakesNoCode() {
		String open = read(add("admin", system("Open " + unique("open"), "Talep", unique("open"), null)), "$.system.id");
		DemoCodes.forget("admin");
		try {
			String adminCode = DemoCodes.current(demo, "admin");
			Map<String, Object> before = DemoCodes.stateOf("admin");
			long end = endOfTrail();

			for (String sent : List.of(adminCode, DemoCodes.wrongLike(adminCode))) {
				// a body that is not valid, the reserved code and an address that is not one (PrivateWebhookTests has
				// a private one)
				assertThat(addWith(sent, system("", "Talep", unique("blank"), null))).hasStatus(HttpStatus.BAD_REQUEST);
				assertThat(addWith(sent, system("Name", "Talep", "trade-order", null)))
					.hasStatus(HttpStatus.BAD_REQUEST);
				assertThat(addWith(sent, system("Name", "Talep", unique("ftp"), "ftp://example.com/hook")))
					.hasStatus(HttpStatus.BAD_REQUEST);
				// a code that is taken
				MvcTestResult taken = addWith(sent, system("Name", "Talep", "price-change", null));
				assertThat(taken).hasStatus(HttpStatus.CONFLICT);
				assertThat(taken).bodyJson().extractingPath("$.reason").isEqualTo("CODE_TAKEN");
				// a system of the demo, and one that is not there
				MvcTestResult demoSystem = renewWith(sent, DemoSystems.PRICE_CHANGES.toString());
				assertThat(demoSystem).hasStatus(HttpStatus.CONFLICT);
				assertThat(demoSystem).bodyJson().extractingPath("$.reason").isEqualTo("DEMO_DATA");
				assertThat(renewWith(sent, UUID.randomUUID().toString())).hasStatus(HttpStatus.NOT_FOUND);
				// opening again: a system of the demo, one that is not there, and one that is open already
				MvcTestResult demoReopened = reopenWith(sent, DemoSystems.PRICE_CHANGES.toString());
				assertThat(demoReopened).hasStatus(HttpStatus.CONFLICT);
				assertThat(demoReopened).bodyJson().extractingPath("$.reason").isEqualTo("DEMO_DATA");
				assertThat(reopenWith(sent, UUID.randomUUID().toString())).hasStatus(HttpStatus.NOT_FOUND);
				assertThat(reopenWith(sent, open)).hasStatus(HttpStatus.NO_CONTENT);
			}

			assertThat(DemoCodes.stateOf("admin")).isEqualTo(before);
			assertThat(endOfTrail()).isEqualTo(end);
			assertTheKeyWorks(DemoSystems.PRICE_CHANGES_KEY);
			assertThat(addWith(adminCode, system("Name", "Talep", unique("after"), null)))
				.hasStatus(HttpStatus.CREATED);
		}
		finally {
			DemoCodes.forget("admin");
		}
	}

	@Test
	void aSystemAddedWithBothRequestTypesHasBothInTheTrail() {
		String code = unique("both");

		MvcTestResult added = add("admin", system("Both " + code, "Fiyat değişikliği", "Price change", code, null));

		assertThat(added).hasStatus(HttpStatus.CREATED);
		assertThat(added).bodyJson().extractingPath("$.system").asMap()
			.containsEntry("requestTypeTr", "Fiyat değişikliği").containsEntry("requestTypeEn", "Price change");
		assertThat(changesOf(trailOf(read(added, "$.system.id")).getFirst())).containsExactly(
				"name: null -> Both " + code, "requestTypeTr: null -> Fiyat değişikliği",
				"requestTypeEn: null -> Price change", "code: null -> " + code);
	}

	@Test
	void aSystemAddedWithOnlyATurkishRequestTypeRecordsNoEnglishOne() {
		String code = unique("turkish");

		MvcTestResult added = add("admin", system("Turkish " + code, "Talep", code, null));

		assertThat(added).hasStatus(HttpStatus.CREATED);
		assertThat(added).bodyJson().extractingPath("$.system.requestTypeEn").isNull();
		assertThat(changesOf(trailOf(read(added, "$.system.id")).getFirst()))
			.containsExactly("name: null -> Turkish " + code, "requestTypeTr: null -> Talep", "code: null -> " + code);
	}

	@Test
	void clearingOneRequestTypeStoresItAsNotGivenAndTheOtherStillShows() {
		String code = unique("cleared");
		String id = read(add("admin", system("Cleared " + code, "Fiyat değişikliği", "Price change", code, null)),
				"$.system.id");

		MvcTestResult changed = change("admin", id, systemChange("Cleared " + code, "Fiyat değişikliği", "  ", null));

		assertThat(changed).hasStatusOk();
		assertThat(changed).bodyJson().extractingPath("$.requestTypeEn").isNull();
		assertThat(changesOf(trailOf(id).getFirst())).containsExactly("requestTypeEn: Price change -> null");
		assertThat(jdbc.queryForObject("SELECT request_type_en FROM connected_system WHERE id = ?::uuid", String.class,
				id)).isNull();
		MvcTestResult types = demo.as("admin", mvc.get().uri("/api/request-types"));
		assertThat(types).bodyJson().extractingPath("$[?(@.type == '" + code + "')].nameTr").asArray()
			.containsExactly("Fiyat değişikliği");
		assertThat(types).bodyJson().extractingPath("$[?(@.type == '" + code + "')].nameEn").asArray()
			.containsExactly((Object) null);
		assertThat(demo.as("admin", mvc.get().uri("/api/audit/check")))
			.bodyJson().extractingPath("$.intact").isEqualTo(true);
	}

	@Test
	void clearingBothRequestTypesIsRefusedAndChangesNothing() {
		String code = unique("named");
		String id = read(add("admin", system("Named " + code, "Fiyat değişikliği", "Price change", code, null)),
				"$.system.id");
		long end = endOfTrail();

		assertThat(change("admin", id, systemChange("Renamed " + code, "", "   ", null)))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(change("admin", id, systemChange("Renamed " + code, null, null, null)))
			.hasStatus(HttpStatus.BAD_REQUEST);

		assertThat(endOfTrail()).isEqualTo(end);
		assertThat(demo.as("admin", mvc.get().uri(ADMIN_SYSTEMS)))
			.bodyJson().extractingPath("$[?(@.id == '" + id + "')]").asArray().singleElement()
			.asInstanceOf(InstanceOfAssertFactories.MAP)
			.containsEntry("name", "Named " + code)
			.containsEntry("requestTypeTr", "Fiyat değişikliği")
			.containsEntry("requestTypeEn", "Price change");
	}

	@Test
	void aSystemWithoutAWebhookHasThreeValuesInTheTrail() {
		String code = unique("quiet");

		MvcTestResult added = add("admin", system("Quiet " + code, "Talep", code, null));

		assertThat(added).hasStatus(HttpStatus.CREATED);
		assertThat(added).bodyJson().extractingPath("$.system.webhookUrl").isNull();
		assertThat(changesOf(trailOf(read(added, "$.system.id")).getFirst()))
			.containsExactly("name: null -> Quiet " + code, "requestTypeTr: null -> Talep", "code: null -> " + code);
	}

	@Test
	void theListShowsEverySystemByName() {
		String code = unique("listed");
		String id = read(add("admin", system("Aaa " + code, "Talep", code, WEBHOOK)), "$.system.id");

		MvcTestResult list = demo.as("admin", mvc.get().uri(ADMIN_SYSTEMS));

		assertThat(list).hasStatusOk();
		List<String> names = JsonPath.read(text(list), "$[*].name");
		assertThat(names).isSortedAccordingTo(TURKISH);
		assertThat(names).contains("Aaa " + code, "Duyuru sistemi", "Online mağaza");
		// the demo systems are in it, with the codes their requests are filed under
		assertThat(list).bodyJson().extractingPath("$[?(@.id == '" + DemoSystems.PRICE_CHANGES + "')]").asArray()
			.singleElement().asInstanceOf(InstanceOfAssertFactories.MAP)
			.containsEntry("code", "price-change")
			.containsEntry("requestTypeTr", "Fiyat değişikliği")
			.containsEntry("webhookUrl", null)
			.containsEntry("active", true);
		assertThat(list).bodyJson().extractingPath("$[?(@.id == '" + id + "')].code").asArray().containsExactly(code);
		// and no key, hash or secret is in any of it
		assertThat(list).bodyText().doesNotContain("mlas_", "whsec_", DemoSystems.PRICE_CHANGES_KEY,
				SystemKey.hash(DemoSystems.PRICE_CHANGES_KEY));
	}

	@Test
	void theListFollowsTheTurkishAlphabet() {
		String mark = unique("alphabet");
		// the letters of the Turkish alphabet that are not among A to Z sit beside their neighbours, not after Z
		for (String name : List.of("Zeynep", "Şule", "Çağla", "Ömer", "İpek", "Ayşe", "Ümit", "Işık")) {
			assertThat(add("admin", system(name + " " + mark, "Talep", unique("tr"), null)))
				.hasStatus(HttpStatus.CREATED);
		}

		List<String> names = JsonPath.read(text(demo.as("admin", mvc.get().uri(ADMIN_SYSTEMS))), "$[*].name");

		assertThat(names).isSortedAccordingTo(TURKISH);
		assertThat(names.stream().filter(name -> name.endsWith(" " + mark))
			.map(name -> name.substring(0, name.indexOf(' ')))).containsExactly("Ayşe", "Çağla", "Işık", "İpek", "Ömer",
					"Şule", "Ümit", "Zeynep");
	}

	// Renewing the key

	@Test
	void renewingTheKeyStopsTheOldOne() {
		String code = unique("renewed");
		MvcTestResult added = add("admin", system("Renewed " + code, "Talep", code, null));
		String id = read(added, "$.system.id");
		String oldKey = read(added, "$.key");
		String oldSecret = read(added, "$.webhookSecret");
		// a request of the system that waits for approval, sent under the old key
		String sentId = "waiting-" + code;
		String requestId = read(send(oldKey, requestBody(sentId, 1, "Bekleyen talep")), "$.requestId");
		assertTheKeyWorks(oldKey);

		MvcTestResult renewed = renew("admin", id);

		assertThat(renewed).hasStatusOk();
		// the new key and secret are in this answer alone: nothing may keep a copy of it
		assertThat(renewed.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
		assertThat(renewed).bodyJson().extractingPath("$").asMap().containsOnlyKeys("key", "webhookSecret");
		String newKey = read(renewed, "$.key");
		String newSecret = read(renewed, "$.webhookSecret");
		assertThat(newKey).startsWith("mlas_").isNotEqualTo(oldKey);
		assertThat(newSecret).startsWith("whsec_").isNotEqualTo(oldSecret);
		// the old key is refused from that moment, the new one works
		assertTheKeyIsRefused(oldKey);
		assertTheKeyWorks(newKey);
		// what the database keeps is the new hash and the new secret, sealed
		var row = jdbc.queryForMap("SELECT key_hash, webhook_secret FROM connected_system WHERE id = ?::uuid", id);
		assertThat(row.get("key_hash")).isEqualTo(SystemKey.hash(newKey));
		assertThat(cipher.decrypt((String) row.get("webhook_secret"))).isEqualTo(newSecret);
		// the system, its code and its requests stay as they were: the new key reads the waiting one, and cancels it
		assertThat(get(newKey, sentId)).hasStatusOk()
			.bodyJson().extractingPath("$.requestId").isEqualTo(requestId);
		assertThat(get(newKey, sentId)).bodyJson().extractingPath("$.status").isEqualTo("PENDING_APPROVAL");
		assertThat(get(oldKey, sentId)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(demo.as("admin", mvc.get().uri(ADMIN_SYSTEMS)))
			.bodyJson().extractingPath("$[?(@.id == '" + id + "')].code").asArray().containsExactly(code);
		assertThat(mvc.post().uri("/api/requests/{id}/cancel", sentId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + newKey).exchange()).hasStatus(HttpStatus.NO_CONTENT);

		// who and when, and no value to record: the key, its hash and the secret never enter the trail
		Map<String, Object> entry = trailOf(id).getFirst();
		assertThat(entry).containsEntry("action", "SYSTEM_KEY_RENEWED")
			.containsEntry("actorId", "00000000-0000-0000-0000-000000000099")
			.containsEntry("title", "Renewed " + code)
			.containsEntry("changes", List.of());
		assertThat(trailOf(id).toString()).doesNotContain(oldKey, newKey, oldSecret, newSecret, SystemKey.hash(oldKey),
				SystemKey.hash(newKey));
	}

	@Test
	void aClosedSystemsKeyCanBeRenewedAndWorksOnceTheSystemIsOpenAgain() {
		String code = unique("renewed-closed");
		MvcTestResult added = add("admin", system("Away " + code, "Talep", code, null));
		String id = read(added, "$.system.id");
		String oldKey = read(added, "$.key");
		assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);

		MvcTestResult renewed = renew("admin", id);

		assertThat(renewed).hasStatusOk();
		String newKey = read(renewed, "$.key");
		// closed, the system refuses every key, the new one too
		assertTheKeyIsRefused(newKey);
		assertThat(reopen("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
		assertTheKeyWorks(newKey);
		assertTheKeyIsRefused(oldKey);
	}

	// Changing

	@Test
	void anAdminChangesNameTypeAndWebhook() {
		String code = unique("changed");
		String id = read(add("admin", system("Changed " + code, "Eski talep", code, null)), "$.system.id");

		MvcTestResult changed = change("admin", id,
				systemChange("Yeni ad " + code, "Yeni talep", "https://hooks.example.org/gate"));

		assertThat(changed).hasStatusOk();
		assertThat(changed).bodyJson().extractingPath("$").asMap()
			.containsOnlyKeys("id", "name", "requestTypeTr", "requestTypeEn", "code", "webhookUrl", "active",
					"createdAt", "demo")
			.containsEntry("id", id)
			.containsEntry("name", "Yeni ad " + code)
			.containsEntry("requestTypeTr", "Yeni talep")
			.containsEntry("code", code)
			.containsEntry("webhookUrl", "https://hooks.example.org/gate")
			.containsEntry("active", true);
		// the list and the names of request types show it
		assertThat(demo.as("admin", mvc.get().uri(ADMIN_SYSTEMS)))
			.bodyJson().extractingPath("$[?(@.id == '" + id + "')].name").asArray().containsExactly("Yeni ad " + code);
		MvcTestResult types = demo.as("admin", mvc.get().uri("/api/request-types"));
		assertThat(types).bodyJson().extractingPath("$[?(@.type == '" + code + "')].nameTr").asArray()
			.containsExactly("Yeni talep");
		assertThat(types).bodyJson().extractingPath("$[?(@.type == '" + code + "')].system").asArray()
			.containsExactly("Yeni ad " + code);

		// the three values that changed, before and after, in the order the system has them; the entry is named for the
		// system as it is now
		Map<String, Object> entry = trailOf(id).getFirst();
		assertThat(entry).containsEntry("action", "SYSTEM_CHANGED")
			.containsEntry("actorId", "00000000-0000-0000-0000-000000000099")
			.containsEntry("title", "Yeni ad " + code);
		assertThat(changesOf(entry)).containsExactly("name: Changed " + code + " -> Yeni ad " + code,
				"requestTypeTr: Eski talep -> Yeni talep", "webhookUrl: null -> https://hooks.example.org/gate");

		// a webhook that is left out is taken away, and only that is recorded
		assertThat(change("admin", id, systemChange("Yeni ad " + code, "Yeni talep", null))).hasStatusOk()
			.bodyJson().extractingPath("$.webhookUrl").isNull();
		assertThat(changesOf(trailOf(id).getFirst()))
			.containsExactly("webhookUrl: https://hooks.example.org/gate -> null");

		// names with Turkish letters, addresses and values that were not there: every entry hashes as it was recorded
		assertThat(demo.as("admin", mvc.get().uri("/api/audit/check")))
			.bodyJson().extractingPath("$.intact").isEqualTo(true);
	}

	@Test
	void savingASystemAsItIsRecordsNothing() {
		String code = unique("unchanged");
		String id = read(add("admin", system("Same " + code, "Talep", code, WEBHOOK)), "$.system.id");
		long end = endOfTrail();

		MvcTestResult saved = change("admin", id, systemChange("Same " + code, "Talep", WEBHOOK));

		assertThat(saved).hasStatusOk();
		assertThat(saved).bodyJson().extractingPath("$.webhookUrl").isEqualTo(WEBHOOK);
		assertThat(endOfTrail()).isEqualTo(end);
	}

	@Test
	void theCodeDoesNotChange() {
		String code = unique("fixed");
		String id = read(add("admin", system("Fixed " + code, "Talep", code, null)), "$.system.id");

		// a body that says otherwise: what it says of the code is not read
		MvcTestResult changed = change("admin", id, "{\"name\":\"Fixed " + code + "\",\"requestTypeTr\":\"Başka talep\","
				+ "\"webhookUrl\":null,\"code\":\"somebody-else\"}");

		assertThat(changed).hasStatusOk();
		assertThat(changed).bodyJson().extractingPath("$.code").isEqualTo(code);
		assertThat(jdbc.queryForObject("SELECT code FROM connected_system WHERE id = ?::uuid", String.class, id))
			.isEqualTo(code);
		// only the type changed, and the code that was sent is not in the trail
		assertThat(changesOf(trailOf(id).getFirst())).containsExactly("requestTypeTr: Talep -> Başka talep");
	}

	// Closing and reopening

	@Test
	void closingAndReopening() {
		String code = unique("closing");
		MvcTestResult added = add("admin", system("Closing " + code, "Talep", code, null));
		String id = read(added, "$.system.id");
		String key = read(added, "$.key");
		assertTheKeyWorks(key);

		assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);

		assertTheKeyIsRefused(key);
		assertThat(demo.as("admin", mvc.get().uri(ADMIN_SYSTEMS)))
			.bodyJson().extractingPath("$[?(@.id == '" + id + "')].active").asArray().containsExactly(false);
		// who, when, what: no values to record
		Map<String, Object> closed = trailOf(id).getFirst();
		assertThat(closed).containsEntry("action", "SYSTEM_CLOSED")
			.containsEntry("actorId", "00000000-0000-0000-0000-000000000099")
			.containsEntry("title", "Closing " + code)
			.containsEntry("changes", List.of());
		// a closed system keeps its code: nobody else gets it
		MvcTestResult refused = add("admin", system("Another", "Talep", code, null));
		assertThat(refused).hasStatus(HttpStatus.CONFLICT);
		assertThat(refused).bodyJson().extractingPath("$.reason").isEqualTo("CODE_TAKEN");

		assertThat(reopen("admin", id)).hasStatus(HttpStatus.NO_CONTENT);

		// the key it had works again
		assertTheKeyWorks(key);
		assertThat(demo.as("admin", mvc.get().uri(ADMIN_SYSTEMS)))
			.bodyJson().extractingPath("$[?(@.id == '" + id + "')].active").asArray().containsExactly(true);
		Map<String, Object> reopened = trailOf(id).getFirst();
		assertThat(reopened).containsEntry("action", "SYSTEM_REOPENED").containsEntry("changes", List.of())
			.containsEntry("title", "Closing " + code);
		assertThat(trailOf(id)).extracting(entry -> entry.get("action"))
			.containsExactly("SYSTEM_REOPENED", "SYSTEM_CLOSED", "SYSTEM_ADDED");
	}

	@Test
	void closingOrReopeningWhatIsAlreadySoChangesNothing() {
		String code = unique("twice");
		String id = read(add("admin", system("Twice " + code, "Talep", code, null)), "$.system.id");
		long end = endOfTrail();

		// open already
		assertThat(reopen("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(endOfTrail()).isEqualTo(end);

		assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
		end = endOfTrail();

		// closed already: no second entry
		assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(endOfTrail()).isEqualTo(end);
	}

	// What is refused

	@Test
	void limitsAreChecked() {
		String free = unique("limits");
		long count = jdbc.queryForObject("SELECT count(*) FROM connected_system", Long.class);
		long end = endOfTrail();

		List<String> refused = new ArrayList<>(List.of(
				// the code: 2 to 40 characters, lower-case letters, digits and hyphens, the first a letter
				rawSystem("\"Name\"", "\"Talep\"", "\"trade-order\"", "null"),
				rawSystem("\"Name\"", "\"Talep\"", "\"Bad Code\"", "null"),
				rawSystem("\"Name\"", "\"Talep\"", "\"a\"", "null"),
				rawSystem("\"Name\"", "\"Talep\"", "\"1abc\"", "null"),
				rawSystem("\"Name\"", "\"Talep\"", "\"-abc\"", "null"),
				rawSystem("\"Name\"", "\"Talep\"", "\"ab_c\"", "null"),
				rawSystem("\"Name\"", "\"Talep\"", "\"ABC\"", "null"),
				rawSystem("\"Name\"", "\"Talep\"", "\"" + "a".repeat(41) + "\"", "null"),
				rawSystem("\"Name\"", "\"Talep\"", "\"\"", "null"),
				rawSystem("\"Name\"", "\"Talep\"", "null", "null"),
				// the name and the type of request: there, at most 60 characters, and no NUL, which PostgreSQL takes
				// in no text
				rawSystem("\"\"", "\"Talep\"", json(free), "null"),
				rawSystem("\"   \"", "\"Talep\"", json(free), "null"),
				rawSystem("null", "\"Talep\"", json(free), "null"),
				rawSystem("\"" + "n".repeat(61) + "\"", "\"Talep\"", json(free), "null"),
				rawSystem("\"Ada\\u0000Lovelace\"", "\"Talep\"", json(free), "null"),
				rawSystem("\"Name\"", "\"\"", json(free), "null"),
				rawSystem("\"Name\"", "\"   \"", json(free), "null"),
				rawSystem("\"Name\"", "null", json(free), "null"),
				rawSystem("\"Name\"", "\"" + "t".repeat(61) + "\"", json(free), "null"),
				rawSystem("\"Name\"", "\"Ada\\u0000Lovelace\"", json(free), "null"),
				"{}", "[]", "not json"));
		// the webhook address: http or https, and a host
		for (String address : NOT_ADDRESSES) {
			refused.add(rawSystem("\"Name\"", "\"Talep\"", json(free), json(address)));
		}
		for (String body : refused) {
			assertThat(add("admin", body)).as(body).hasStatus(HttpStatus.BAD_REQUEST);
		}
		assertThat(demo.as("admin", mvc.post().uri(ADMIN_SYSTEMS))).hasStatus(HttpStatus.BAD_REQUEST);
		// the reserved code is told as such
		assertThat(add("admin", system("Name", "Talep", "trade-order", null))).bodyJson().extractingPath("$.detail")
			.asString().contains("trade-order", "reserved");

		// nothing was made, and nothing was recorded
		assertThat(jdbc.queryForObject("SELECT count(*) FROM connected_system", Long.class)).isEqualTo(count);
		assertThat(endOfTrail()).isEqualTo(end);

		// a code that is taken: a demo one, and one that was just added
		MvcTestResult takenByTheDemo = add("admin", system("Name", "Talep", "price-change", null));
		assertThat(takenByTheDemo).hasStatus(HttpStatus.CONFLICT);
		assertThat(takenByTheDemo).bodyJson().extractingPath("$.reason").isEqualTo("CODE_TAKEN");
		assertThat(add("admin", system("Name", "Talep", free, null))).hasStatus(HttpStatus.CREATED);
		MvcTestResult taken = add("admin", system("Name", "Talep", free, null));
		assertThat(taken).hasStatus(HttpStatus.CONFLICT);
		assertThat(taken).bodyJson().extractingPath("$.detail").isEqualTo("This code is taken.");
		// the web app words a refusal itself, by this name, and not by the English of the detail
		assertThat(taken).bodyJson().extractingPath("$.reason").isEqualTo("CODE_TAKEN");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM connected_system", Long.class)).isEqualTo(count + 1);
		assertThat(endOfTrail()).isEqualTo(end + 1);
	}

	@Test
	void changesAreChecked() {
		String code = unique("limited");
		String id = read(add("admin", system("Limited " + code, "Talep", code, WEBHOOK)), "$.system.id");
		long end = endOfTrail();

		List<String> refused = new ArrayList<>(List.of(
				rawChange("\"\"", "\"Talep\"", "null"), rawChange("\"   \"", "\"Talep\"", "null"),
				rawChange("null", "\"Talep\"", "null"), rawChange("\"" + "n".repeat(61) + "\"", "\"Talep\"", "null"),
				rawChange("\"Ada\\u0000Lovelace\"", "\"Talep\"", "null"), rawChange("\"Name\"", "\"\"", "null"),
				rawChange("\"Name\"", "null", "null"), rawChange("\"Name\"", "\"" + "t".repeat(61) + "\"", "null"),
				rawChange("\"Name\"", "\"Ada\\u0000Lovelace\"", "null"), "{}", "[]", "not json"));
		for (String address : NOT_ADDRESSES) {
			refused.add(rawChange("\"Name\"", "\"Talep\"", json(address)));
		}
		for (String body : refused) {
			assertThat(change("admin", id, body)).as(body).hasStatus(HttpStatus.BAD_REQUEST);
		}
		assertThat(demo.as("admin", mvc.put().uri(ADMIN_SYSTEMS + "/{id}", id))).hasStatus(HttpStatus.BAD_REQUEST);

		assertThat(endOfTrail()).isEqualTo(end);
		assertThat(jdbc.queryForMap("SELECT name, request_type_tr, webhook_url FROM connected_system WHERE id = ?::uuid",
				id))
			.containsEntry("name", "Limited " + code).containsEntry("request_type_tr", "Talep")
			.containsEntry("webhook_url", WEBHOOK);
	}

	/**
	 * The gate's HTTP client sends no user name or password from an address, and the address is shown on every admin's
	 * list and kept for good in the audit trail: one with them is refused, and nothing of it is kept.
	 */
	@Test
	void aSystemIsNotConnectedWithAUserNameOrAPasswordInItsWebhook() {
		String code = unique("userinfo");
		long count = jdbc.queryForObject("SELECT count(*) FROM connected_system", Long.class);
		long end = endOfTrail();

		for (String address : List.of("https://svc:S3cret@hooks.example.com/x", "http://hook@shop.example.com/hook",
				"http://@shop.example.com/hook")) {
			MvcTestResult refused = add("admin", system("Name", "Talep", code, address));

			assertThat(refused).as(address).hasStatus(HttpStatus.BAD_REQUEST);
			assertThat(refused).bodyJson().extractingPath("$.detail")
				.isEqualTo("The webhook address must have no user name or password");
			assertThat(refused).bodyText().doesNotContain("S3cret");
		}

		assertThat(jdbc.queryForObject("SELECT count(*) FROM connected_system", Long.class)).isEqualTo(count);
		assertThat(endOfTrail()).isEqualTo(end);
	}

	@Test
	void aSystemDoesNotTakeAUserNameOrAPasswordIntoItsWebhook() {
		String code = unique("userinfo");
		String id = read(add("admin", system("Userinfo " + code, "Talep", code, WEBHOOK)), "$.system.id");
		long end = endOfTrail();

		for (String address : List.of("https://svc:S3cret@hooks.example.com/x", "http://hook@shop.example.com/hook",
				"http://@shop.example.com/hook")) {
			MvcTestResult refused = change("admin", id, systemChange("Userinfo " + code, "Talep", address));

			assertThat(refused).as(address).hasStatus(HttpStatus.BAD_REQUEST);
			assertThat(refused).bodyJson().extractingPath("$.detail")
				.isEqualTo("The webhook address must have no user name or password");
		}

		// the system keeps the address it had, and nothing was recorded
		assertThat(jdbc.queryForObject("SELECT webhook_url FROM connected_system WHERE id = ?::uuid", String.class, id))
			.isEqualTo(WEBHOOK);
		assertThat(endOfTrail()).isEqualTo(end);
	}

	@Test
	void aWebhookMayGoToAnInternalAddress() {
		// a host is all that is asked of the address: the systems an approval gate serves are usually internal
		// services, and the trail keeps the address with every change
		for (String address : List.of("http://localhost:8080/hook", "http://127.0.0.1/hook",
				"http://10.1.2.3:9000/approval", "https://[::1]:8443/hook", "http://orders.internal/approval")) {
			MvcTestResult added = add("admin", system("Internal", "Talep", unique("internal"), address));

			assertThat(added).as(address).hasStatus(HttpStatus.CREATED);
			assertThat(added).bodyJson().extractingPath("$.system.webhookUrl").isEqualTo(address);
		}
	}

	@Test
	void anUnknownSystemIsNotFound() {
		String nobody = UUID.randomUUID().toString();
		long end = endOfTrail();

		for (MvcTestResult answer : List.of(change("admin", nobody, systemChange("Nobody", "Talep", null)),
				renew("admin", nobody), close("admin", nobody), reopen("admin", nobody))) {
			assertThat(answer).hasStatus(HttpStatus.NOT_FOUND);
			assertThat(answer).bodyJson().extractingPath("$.detail").isEqualTo("No system with id " + nobody);
		}
		assertThat(endOfTrail()).isEqualTo(end);
	}

	/**
	 * The two systems of the demo have keys that the README publishes, and everyone who tries the demo shares them: one
	 * visitor renewing or closing one would break it for all the others. They stay as shipped while the demo data is
	 * on: no change, no new key, no closing, no opening. The systems an admin adds are not the demo's, and are managed
	 * as ever.
	 */
	@Test
	void theDemoSystemsStayAsShipped() {
		long end = endOfTrail();

		for (UUID demoSystem : DemoSystems.ALL) {
			String id = demoSystem.toString();
			List<Supplier<MvcTestResult>> asks = List.of(
					() -> change("admin", id, systemChange("Someone Else", "Başka talep", WEBHOOK)),
					() -> renew("admin", id), () -> close("admin", id), () -> reopen("admin", id));
			for (Supplier<MvcTestResult> ask : asks) {
				MvcTestResult refused = ask.get();

				assertThat(refused).as("the demo system %s", id).hasStatus(HttpStatus.CONFLICT);
				assertThat(refused).bodyJson().extractingPath("$.detail")
					.isEqualTo("Not available with the demo data.");
				assertThat(refused).bodyJson().extractingPath("$.reason").isEqualTo("DEMO_DATA");
			}
		}

		// nothing was recorded, and they are as they were: open, with the details they started with, and with the keys
		// the README gives
		assertThat(endOfTrail()).isEqualTo(end);
		assertThat(jdbc.queryForMap("SELECT name, request_type_tr, webhook_url, key_hash, active FROM connected_system "
				+ "WHERE id = ?", DemoSystems.PRICE_CHANGES))
			.containsEntry("name", "Online mağaza").containsEntry("request_type_tr", "Fiyat değişikliği")
			.containsEntry("webhook_url", null).containsEntry("key_hash", SystemKey.hash(DemoSystems.PRICE_CHANGES_KEY))
			.containsEntry("active", true);
		assertTheKeyWorks(DemoSystems.PRICE_CHANGES_KEY);
		assertTheKeyWorks(DemoSystems.ANNOUNCEMENTS_KEY);

		// a system that was added is not a demo system
		String code = unique("not-demo");
		MvcTestResult added = add("admin", system("Not demo " + code, "Talep", code, null));
		String id = read(added, "$.system.id");
		assertThat(change("admin", id, systemChange("Still not demo " + code, "Talep", null))).hasStatusOk();
		assertThat(renew("admin", id)).hasStatusOk();
		assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(reopen("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
	}

	/**
	 * The screen offers nothing to do to the demo's own systems, which would only be refused, so every row says whether
	 * it is one: the systems of {@link DemoSystems}, while the demo data is on, and no system an admin adds. The answers
	 * that give one system say it too.
	 */
	@Test
	void theDemosOwnSystemsSayTheyAre() {
		String code = unique("not-demo-flag");
		MvcTestResult added = add("admin", system("Not demo " + code, "Talep", code, null));
		String id = read(added, "$.system.id");

		MvcTestResult list = demo.as("admin", mvc.get().uri(ADMIN_SYSTEMS));

		assertThat(list).bodyJson().extractingPath("$[?(@.demo == true)].id").asArray()
			.containsExactlyInAnyOrderElementsOf(DemoSystems.ALL.stream().map(UUID::toString).toList());
		assertThat(list).bodyJson().extractingPath("$[?(@.id == '" + id + "')].demo").asArray().containsExactly(false);
		// the system that was added, in the answers that give it
		assertThat(added).bodyJson().extractingPath("$.system.demo").isEqualTo(false);
		MvcTestResult changed = change("admin", id, systemChange("Still not demo " + code, "Talep", null));
		assertThat(changed).hasStatusOk();
		assertThat(changed).bodyJson().extractingPath("$.demo").isEqualTo(false);
	}

	@Test
	void onlyAdminsManageSystems() {
		// the id of a system that is there: whoever is refused is refused before anyone looks for it
		String someone = DemoSystems.PRICE_CHANGES.toString();
		long count = jdbc.queryForObject("SELECT count(*) FROM connected_system", Long.class);
		long end = endOfTrail();

		// approver5 sends a code of their own when adding, which would be accepted were the role not checked: the
		// refusal is the role's, and names no violation of a code
		MvcTestResult addedByApprover = demo.withCode("approver5", mvc.post().uri(ADMIN_SYSTEMS)
			.contentType(MediaType.APPLICATION_JSON).content(system("Forbidden", "Talep", unique("forbidden"), null)));
		assertThat(addedByApprover).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(addedByApprover).bodyText().doesNotContain("violation");
		for (String caller : List.of("approver5", "trader", "requester")) {
			assertThat(demo.as(caller, mvc.get().uri(ADMIN_SYSTEMS))).as("list by %s", caller)
				.hasStatus(HttpStatus.FORBIDDEN);
			assertThat(demo.as(caller, mvc.post().uri(ADMIN_SYSTEMS).contentType(MediaType.APPLICATION_JSON)
				.content(system("Forbidden", "Talep", unique("forbidden"), null)))).as("add by %s", caller)
				.hasStatus(HttpStatus.FORBIDDEN);
			assertThat(demo.as(caller, mvc.put().uri(ADMIN_SYSTEMS + "/{id}", someone)
				.contentType(MediaType.APPLICATION_JSON).content(systemChange("Forbidden", "Talep", null))))
				.as("change by %s", caller).hasStatus(HttpStatus.FORBIDDEN);
			for (String action : List.of("renew-key", "close", "reopen")) {
				assertThat(demo.as(caller, mvc.post().uri(ADMIN_SYSTEMS + "/{id}/" + action, someone)))
					.as("%s by %s", action, caller).hasStatus(HttpStatus.FORBIDDEN);
			}
		}
		// and nobody without a token, or with the key of a system: it opens /api/requests and nothing else
		assertThat(mvc.get().uri(ADMIN_SYSTEMS)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(mvc.post().uri(ADMIN_SYSTEMS + "/{id}/close", someone)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(mvc.get().uri(ADMIN_SYSTEMS).header(HttpHeaders.AUTHORIZATION,
				"Bearer " + DemoSystems.PRICE_CHANGES_KEY)).hasStatus(HttpStatus.UNAUTHORIZED);

		assertThat(jdbc.queryForObject("SELECT count(*) FROM connected_system", Long.class)).isEqualTo(count);
		assertThat(endOfTrail()).isEqualTo(end);
		assertTheKeyWorks(DemoSystems.PRICE_CHANGES_KEY);
	}

	// Whoever else is changing

	/**
	 * Two admins change the same system at the same moment: the first commits only once the second is waiting behind
	 * it, so the two overlap every time. The second then replaces what the first made, not what the first replaced, and
	 * the trail says so.
	 */
	@Test
	void concurrentChangesRecordWhatEachOneReplaced() throws Exception {
		String code = unique("raced");
		AddedSystem added = administration.add(DemoUsers.ADMIN, new NewSystem("Raced " + code, "Talep", null, code,
				null));
		UUID id = added.system().id();
		SystemChange toFirst = new SystemChange("First " + code, "Talep", null, null);
		SystemChange toSecond = new SystemChange("Second " + code, "Talep", null, null);
		List<Future<SystemAdminView>> second = new ArrayList<>();
		try (ExecutorService admins = Executors.newSingleThreadExecutor()) {
			transactions.executeWithoutResult(first -> {
				administration.change(DemoUsers.ADMIN, id, toFirst);
				second.add(admins.submit(() -> administration.change(DemoUsers.ADMIN, id, toSecond)));
				awaitAWaiterBehindThisTransaction(jdbc);
			});
			assertThat(second.getFirst().get(30, TimeUnit.SECONDS).name()).isEqualTo("Second " + code);
		}

		// the latest entry is the second change, and the one before it the first: the second replaced what the first
		// made
		List<Map<String, Object>> trail = trailOf(id.toString());
		assertThat(trail).extracting(entry -> entry.get("action")).containsExactly("SYSTEM_CHANGED", "SYSTEM_CHANGED",
				"SYSTEM_ADDED");
		assertThat(changesOf(trail.get(0))).containsExactly("name: First " + code + " -> Second " + code);
		assertThat(changesOf(trail.get(1))).containsExactly("name: Raced " + code + " -> First " + code);
	}

	/**
	 * Whoever gives a system a new key reads its row first and publishes to the audit trail last. A system that files
	 * a request takes the trail first, in the engine, and the foreign key of the request takes a share of the system's
	 * row last. That would be a deadlock if the admin's lock on the row kept that share out, and PostgreSQL's FOR NO
	 * KEY UPDATE does not: it leaves a share alone. This holds the admin where it could show, in their transaction
	 * with the row locked and the trail not yet taken, and files a request with the key the system has, made before
	 * the renewal. The request comes through while the admin is still there, within a bound, and the admin then goes
	 * on to the end. It stands in for the first step of the renewal, so it pins the strength of the lock; the order of
	 * the steps inside the renewal itself is pinned by {@link #aKeyRenewalPausedBeforeTheTrailLetsASystemFileRequests}.
	 */
	@Test
	void aSystemFilesARequestWhileAnAdminHoldsItsRowToRenewTheKey() throws Exception {
		String code = unique("held");
		MvcTestResult added = add("admin", system("Held " + code, "Talep", code, null));
		UUID id = UUID.fromString(read(added, "$.system.id"));
		String oldKey = read(added, "$.key");
		String filedId = "held-" + code;
		List<Future<MvcTestResult>> filing = new ArrayList<>();
		List<RenewedKey> renewed = new ArrayList<>();
		try (ExecutorService system = Executors.newSingleThreadExecutor()) {
			transactions.executeWithoutResult(admin -> {
				// what renewKey begins with, and holds to the end of the transaction
				repository.findForUpdateById(id);
				filing.add(system.submit(() -> send(oldKey, requestBody(filedId, 0, "Bekleyen talep"))));
				// the system does not wait for the admin
				assertThat(within(filing.getFirst())).hasStatus(HttpStatus.CREATED);
				// the admin goes on: the request is committed, so the trail is free, and the key is renewed
				renewed.add(administration.renewKey(DemoUsers.ADMIN, id));
			});
		}

		assertTheKeyIsRefused(oldKey);
		assertThat(get(renewed.getFirst().key(), filedId)).hasStatusOk();
	}

	/**
	 * The real renewal, held where it is about to write to the audit trail: it has read its system under its lock and
	 * given it the new key, and the trail's lock is next. {@link PausedAdminChanges} holds it there, ahead of the
	 * trail's own listener. A system files a request with the key it has, made before the renewal, and the request must
	 * come through within a bound while the renewal waits. That pins the order of the steps inside {@code renewKey} as
	 * well as the strength of the lock: a step between the change and the publication that wrote the new hash, such as
	 * a query, which writes what is pending first, would take on the row the strong lock that a key is written under,
	 * ahead of the trail's lock. The request would then wait for the renewal with the trail's lock in hand, and the
	 * renewal would wait for the trail: each for the other, which PostgreSQL ends by failing one of them.
	 */
	@Test
	void aKeyRenewalPausedBeforeTheTrailLetsASystemFileRequests() throws Exception {
		String code = unique("paused");
		MvcTestResult added = add("admin", system("Paused " + code, "Talep", code, null));
		UUID id = UUID.fromString(read(added, "$.system.id"));
		String oldKey = read(added, "$.key");
		String filedId = "paused-" + code;
		RenewedKey renewed;
		try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
			Future<RenewedKey> renewal;
			pause.arm(id);
			try {
				renewal = threads.submit(() -> administration.renewKey(DemoUsers.ADMIN, id));
				assertThat(pause.awaitReached()).as("the renewal came to where it publishes").isTrue();

				// the renewal waits there, and the system does not wait for it
				Future<MvcTestResult> filing = threads
					.submit(() -> send(oldKey, requestBody(filedId, 0, "Bekleyen talep")));
				assertThat(within(filing)).hasStatus(HttpStatus.CREATED);
			}
			finally {
				// also when the test failed: the renewal is let go, and nothing is left waiting
				pause.disarm();
			}
			renewed = within(renewal);
		}

		assertTheKeyIsRefused(oldKey);
		assertThat(get(renewed.key(), filedId)).hasStatusOk();
		assertThat(trailOf(id.toString()).getFirst()).containsEntry("action", "SYSTEM_KEY_RENEWED");
	}

	/**
	 * Two admins add the same code at the same moment: one of them is told it is taken, not that it went wrong. The
	 * database refuses the loser's statement, and Hibernate logs that with its whole message: this test leaves that out
	 * of the log of the run, where it would read as a failure, and the application does not.
	 */
	@Test
	void aCodeTakenAtTheSameMomentIsRefused() throws Exception {
		String code = unique("twice");
		NewSystem body = new NewSystem("Added " + code, "Talep", null, code, null);
		List<Future<AddedSystem>> second = new ArrayList<>();
		LoggingSystem logging = LoggingSystem.get(getClass().getClassLoader());
		logging.setLogLevel(HIBERNATE_JDBC_ERRORS, LogLevel.OFF);
		try (ExecutorService admins = Executors.newSingleThreadExecutor()) {
			transactions.executeWithoutResult(first -> {
				administration.add(DemoUsers.ADMIN, body);
				// it found the code free: it was not there yet, and waits for the first to be committed
				second.add(admins.submit(() -> administration.add(DemoUsers.ADMIN, body)));
				awaitAWaiterBehindThisTransaction(jdbc);
			});
			assertThatThrownBy(() -> second.getFirst().get(30, TimeUnit.SECONDS))
				.hasCauseInstanceOf(SystemRefused.class)
				.cause().hasMessage("This code is taken.")
				.isInstanceOfSatisfying(SystemRefused.class,
						refused -> assertThat(refused.reason()).isEqualTo(SystemRefused.Reason.CODE_TAKEN));
		}
		finally {
			logging.setLogLevel(HIBERNATE_JDBC_ERRORS, null);
		}

		assertThat(jdbc.queryForObject("SELECT count(*) FROM connected_system WHERE code = ?", Integer.class, code))
			.isOne();
		assertThat(trailOf(jdbc.queryForObject("SELECT id::text FROM connected_system WHERE code = ?", String.class,
				code))).hasSize(1);
	}

	/**
	 * Holds the publication of an admin's change to one system where the audit trail is about to take its lock: this
	 * listener is ahead of the trail's own, and once armed for a system it waits there until a test lets it go. Not
	 * armed it does nothing, for any change of any test. It belongs to this class alone, so the contexts of the other
	 * test classes are the ones they were.
	 */
	@TestConfiguration(proxyBeanMethods = false)
	static class PausedAdminChanges {

		/** What is being waited for: the system whose change is held, when it is there, and when it may go on. */
		private record Pause(String system, CountDownLatch reached, CountDownLatch release) {
		}

		private volatile Pause armed;

		@EventListener
		@Order(Ordered.HIGHEST_PRECEDENCE)
		void on(AdminChange change) {
			Pause pause = armed;
			if (pause == null || !pause.system().equals(change.target().id())) {
				return;
			}
			pause.reached().countDown();
			try {
				// A bound, so that a test that never lets go does not hold this thread for good
				pause.release().await(60, TimeUnit.SECONDS);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}

		/** From now on, the change of this system waits where the trail would be written. */
		void arm(UUID system) {
			armed = new Pause(system.toString(), new CountDownLatch(1), new CountDownLatch(1));
		}

		/** Whether the change is waiting, within a bound. */
		boolean awaitReached() throws InterruptedException {
			return armed.reached().await(20, TimeUnit.SECONDS);
		}

		/** Lets go of a change that waits and waits for nothing more. Doing it again, or unarmed, does nothing. */
		void disarm() {
			Pause pause = armed;
			armed = null;
			if (pause != null) {
				pause.release().countDown();
			}
		}
	}

	// What the tests do as a person does

	/** Connects a system as the admin does, with the code the demo shows them. */
	private MvcTestResult add(String admin, String body) {
		return demo.withCode(admin, mvc.post().uri(ADMIN_SYSTEMS).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	/** Connects a system as the demo admin, with {@code code} in the header, or without the header when it is null. */
	private MvcTestResult addWith(String code, String body) {
		var request = mvc.post().uri(ADMIN_SYSTEMS).contentType(MediaType.APPLICATION_JSON).content(body);
		return demo.as("admin", code == null ? request : request.header(DemoCodes.HEADER, code));
	}

	private MvcTestResult change(String admin, String id, String body) {
		return demo.as(admin, mvc.put().uri(ADMIN_SYSTEMS + "/{id}", id).contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	/** Renews the key as the admin does, with the code the demo shows them. */
	private MvcTestResult renew(String admin, String id) {
		return demo.withCode(admin, mvc.post().uri(ADMIN_SYSTEMS + "/{id}/renew-key", id));
	}

	/** Renews the key as the demo admin, with {@code code} in the header, or without the header when it is null. */
	private MvcTestResult renewWith(String code, String id) {
		var request = mvc.post().uri(ADMIN_SYSTEMS + "/{id}/renew-key", id);
		return demo.as("admin", code == null ? request : request.header(DemoCodes.HEADER, code));
	}

	private MvcTestResult close(String admin, String id) {
		return demo.as(admin, mvc.post().uri(ADMIN_SYSTEMS + "/{id}/close", id));
	}

	/** Opens the system again as the admin does, with the code the demo shows them. */
	private MvcTestResult reopen(String admin, String id) {
		return demo.withCode(admin, mvc.post().uri(ADMIN_SYSTEMS + "/{id}/reopen", id));
	}

	/** Opens the system again as the demo admin, with {@code code} in the header, or without it when it is null. */
	private MvcTestResult reopenWith(String code, String id) {
		var request = mvc.post().uri(ADMIN_SYSTEMS + "/{id}/reopen", id);
		return demo.as("admin", code == null ? request : request.header(DemoCodes.HEADER, code));
	}

	// What the tests do as a system does

	/** A call with the key of a system, that asks after a request nobody sent. */
	private MvcTestResult probe(String key) {
		return get(key, "nothing-here-" + UUID.randomUUID());
	}

	/** The key opens {@code /api/requests}: the call gets as far as Spring MVC, which finds no request under the id. */
	private void assertTheKeyWorks(String key) {
		assertThat(probe(key)).hasStatus(HttpStatus.NOT_FOUND);
	}

	/** The key is refused, as one nobody holds is. */
	private void assertTheKeyIsRefused(String key) {
		assertThat(probe(key)).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	private MvcTestResult send(String key, String body) {
		return mvc.post().uri("/api/requests")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)
			.exchange();
	}

	private MvcTestResult get(String key, String id) {
		return mvc.get().uri("/api/requests/{id}", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + key).exchange();
	}

	/** A request for {@code requester}, at a level, that the system gives an id of its own. */
	private static String requestBody(String id, int level, String title) {
		return "{\"id\":\"" + id + "\",\"level\":" + level + ",\"requestedBy\":\"requester\",\"title\":\""
				+ title + "\"}";
	}

	// The audit trail

	/** The entries of the trail about one system, the latest first. */
	private List<Map<String, Object>> trailOf(String systemId) {
		MvcTestResult trail = demo.as("admin", mvc.get().uri("/api/audit?limit=200"));
		assertThat(trail).hasStatusOk();
		return JsonPath.read(text(trail), "$[?(@.subject.type == 'system' && @.subject.id == '" + systemId + "')]");
	}

	/** The values an entry records, each as {@code field: before -> after}, with null where a value was not there. */
	@SuppressWarnings("unchecked")
	private static List<String> changesOf(Map<String, Object> entry) {
		return ((List<Map<String, Object>>) entry.get("changes")).stream()
			.map(change -> change.get("field") + ": " + change.get("before") + " -> " + change.get("after"))
			.toList();
	}

	/** Where the trail ends: nothing was recorded while this stays the same. */
	private long endOfTrail() {
		return jdbc.queryForObject("SELECT COALESCE(MAX(seq), 0) FROM audit_entry", Long.class);
	}

	// The bodies

	private static String system(String name, String requestTypeTr, String code, String webhookUrl) {
		return rawSystem(json(name), json(requestTypeTr), json(code), json(webhookUrl));
	}

	/** An added system with a request type in both languages. */
	private static String system(String name, String requestTypeTr, String requestTypeEn, String code,
			String webhookUrl) {
		return "{\"name\":" + json(name) + ",\"requestTypeTr\":" + json(requestTypeTr) + ",\"requestTypeEn\":"
				+ json(requestTypeEn) + ",\"code\":" + json(code) + ",\"webhookUrl\":" + json(webhookUrl) + "}";
	}

	/**
	 * The body of an added system, each value as JSON text: a value of null is sent as null. The request type is the
	 * Turkish one, and the English one is left out.
	 */
	private static String rawSystem(String name, String requestTypeTr, String code, String webhookUrl) {
		return "{\"name\":" + name + ",\"requestTypeTr\":" + requestTypeTr + ",\"code\":" + code
				+ ",\"webhookUrl\":" + webhookUrl + "}";
	}

	private static String systemChange(String name, String requestTypeTr, String webhookUrl) {
		return rawChange(json(name), json(requestTypeTr), json(webhookUrl));
	}

	/** A change with a request type in both languages. */
	private static String systemChange(String name, String requestTypeTr, String requestTypeEn, String webhookUrl) {
		return "{\"name\":" + json(name) + ",\"requestTypeTr\":" + json(requestTypeTr) + ",\"requestTypeEn\":"
				+ json(requestTypeEn) + ",\"webhookUrl\":" + json(webhookUrl) + "}";
	}

	/** The body of a change, each value as JSON text. The request type is the Turkish one, and the English is left out. */
	private static String rawChange(String name, String requestTypeTr, String webhookUrl) {
		return "{\"name\":" + name + ",\"requestTypeTr\":" + requestTypeTr + ",\"webhookUrl\":" + webhookUrl
				+ "}";
	}

	/** Text as JSON, quoted: null is sent as null. Nothing here needs escaping. */
	private static String json(String text) {
		return text == null ? "null" : "\"" + text + "\"";
	}

	private static String unique(String prefix) {
		return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
	}

	/** What a call made on another thread came to. It must come in a bounded time, whatever it waits for. */
	private static <T> T within(Future<T> call) {
		try {
			return call.get(20, TimeUnit.SECONDS);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
		catch (ExecutionException | TimeoutException e) {
			throw new IllegalStateException("The call did not come to an end in time: " + e, e);
		}
	}

	private static String text(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (UnsupportedEncodingException e) {
			throw new IllegalStateException(e);
		}
	}
}

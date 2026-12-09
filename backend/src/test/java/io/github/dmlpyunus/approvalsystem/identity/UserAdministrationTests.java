package io.github.dmlpyunus.approvalsystem.identity;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static io.github.dmlpyunus.approvalsystem.LockWaits.awaitAWaiterBehindThisTransaction;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jayway.jsonpath.JsonPath;
import io.github.dmlpyunus.approvalsystem.DemoCodes;
import io.github.dmlpyunus.approvalsystem.DemoLogin;
import io.github.dmlpyunus.approvalsystem.TestTokens;
import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.UnsupportedEncodingException;
import java.text.Collator;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Admins add, change, close and reopen users through the API, and the audit trail keeps what they did. The demo data
 * is on, so a user an admin adds logs in at once with the password demo, and the resets, which exist only in real use,
 * are refused (RealModeTests has those). The accounts of the demo itself stay as shipped, so every test that changes,
 * closes or opens someone does it to a user it added. The database is shared with the other tests: every user a test
 * adds has a username of its own, and nothing is assumed of the users there already are, except the demo ones. The
 * admin adds a user with the code the demo shows them, which an approver or an admin asks for.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class UserAdministrationTests {

	// 1,000 x 60.00 = 60,000 TL: level 3
	static final String LEVEL_3_ORDER = "{\"symbol\":\"GARAN\",\"side\":\"BUY\",\"quantity\":1000,\"price\":60.00}";

	static final String PHONE = "+905550000123";

	static final String ADMIN_USERS = "/api/admin/users";

	/** The order of the list: by display name, as a Turkish reader has the alphabet. */
	static final Collator TURKISH = Collator.getInstance(Locale.forLanguageTag("tr"));

	/** Where Hibernate logs a statement that the database refused: the loser of a race for a username is one. */
	static final String HIBERNATE_JDBC_ERRORS = "org.hibernate.orm.jdbc.error";

	@Autowired MockMvcTester mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired JwtEncoder jwtEncoder;
	@Autowired UserAdministration administration;
	@Autowired AppUserRepository users;
	@Autowired TransactionTemplate transactions;
	@Autowired PlatformTransactionManager transactionManager;
	DemoLogin demo;

	@BeforeEach
	void setUp() {
		demo = new DemoLogin(mvc);
	}

	// Adding

	@Test
	void anAdminAddsAnApproverWhoLogsInAtOnce() {
		String username = unique("added");

		MvcTestResult added = add("admin", user(username, "APPROVER", 3));

		assertThat(added).hasStatus(HttpStatus.CREATED);
		// the demo data: the password is demo, and nothing is shown to the admin to hand over
		assertThat(added).bodyJson().extractingPath("$.oneTimePassword").isNull();
		assertThat(added).bodyJson().extractingPath("$.user.username").isEqualTo(username);
		assertThat(added).bodyJson().extractingPath("$.user.displayName").isEqualTo("Added " + username);
		assertThat(added).bodyJson().extractingPath("$.user.email").isEqualTo(username + "@example.com");
		assertThat(added).bodyJson().extractingPath("$.user.phoneNumber").isEqualTo(PHONE);
		assertThat(added).bodyJson().extractingPath("$.user.role").isEqualTo("APPROVER");
		assertThat(added).bodyJson().extractingPath("$.user.approvalLevel").isEqualTo(3);
		assertThat(added).bodyJson().extractingPath("$.user.active").isEqualTo(true);
		assertThat(added).bodyJson().extractingPath("$.user.ready").isEqualTo(true);
		String id = read(added, "$.user.id");

		// they log in with it, with their roles and no step to take
		MvcTestResult login = login(username, "demo");
		assertThat(login).hasStatusOk();
		assertThat(login).bodyJson().doesNotHavePath("$.setup");
		assertThat(login).bodyJson().extractingPath("$.user.role").isEqualTo("APPROVER");
		assertThat(login).bodyJson().extractingPath("$.user.approvalLevel").isEqualTo(3);
		// and have a code that is ready, as every approver of the demo has
		assertThat(demo.as(username, mvc.get().uri("/api/auth/code/demo"))).hasStatusOk();

		// a new level-3 request counts them among its approvers, and waits in their queue
		String request = requestOfNewOrder();
		assertThat(demo.as("admin", mvc.get().uri("/api/approvals/{id}", request)))
			.bodyJson().extractingPath("$.eligibleApproverIds").asArray().contains(id);
		assertThat(demo.as(username, mvc.get().uri("/api/approvals/pending")))
			.bodyJson().extractingPath("$[*].id").asArray().contains(request);

		// the trail: who, what, and the six values the user began with, after only
		List<Map<String, Object>> trail = trailOf(id);
		assertThat(trail).hasSize(1);
		Map<String, Object> entry = trail.getFirst();
		assertThat(entry).containsEntry("action", "USER_ADDED")
			.containsEntry("actorId", "00000000-0000-0000-0000-000000000099")
			.containsEntry("title", "Added " + username)
			.containsEntry("requestId", null);
		assertThat(changesOf(entry)).containsExactly("displayName: null -> Added " + username,
				"username: null -> " + username, "email: null -> " + username + "@example.com",
				"phoneNumber: null -> " + PHONE, "role: null -> APPROVER", "approvalLevel: null -> 3");
		// no password, and no hash of one, ever
		assertThat(entry.toString()).doesNotContain("demo", "bcrypt", "password", "$2");
	}

	/**
	 * A stolen password alone does not add an approver or an admin: adding one asks for the admin's one-time code, in
	 * the X-One-Time-Code header. No code, or a blank one, is no attempt and is not counted; a wrong one is. A right
	 * code is used up, and the same code again is told as used.
	 */
	@Test
	void anApproverOrAnAdminIsAddedOnlyWithTheAdminsCode() {
		DemoCodes.forget("admin");
		try {
			String code = DemoCodes.current(demo, "admin");
			long users = jdbc.queryForObject("SELECT count(*) FROM app_user", Long.class);
			long end = endOfTrail();

			for (String body : List.of(user(unique("approver"), "APPROVER", 3), user(unique("admin"), "ADMIN", null))) {
				DemoCodes.assertRefusedFor(addWith(null, body), "CODE_REFUSED");
				DemoCodes.assertRefusedFor(addWith(" ", body), "CODE_REFUSED");
			}
			assertThat(DemoCodes.stateOf("admin")).containsEntry("failures", 0).containsEntry("last_step", null);
			DemoCodes.assertRefusedFor(addWith(DemoCodes.wrongLike(code), user(unique("approver"), "APPROVER", 3)),
					"CODE_REFUSED");
			assertThat(DemoCodes.stateOf("admin")).containsEntry("failures", 1);

			// nobody was added, and nothing was recorded
			assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user", Long.class)).isEqualTo(users);
			assertThat(endOfTrail()).isEqualTo(end);

			String username = unique("with-code");
			MvcTestResult added = addWith(code, user(username, "APPROVER", 3));
			assertThat(added).hasStatus(HttpStatus.CREATED);
			assertThat(trailOf(read(added, "$.user.id"))).extracting(entry -> entry.get("action"))
				.containsExactly("USER_ADDED");
			// the code counted once
			MvcTestResult again = addWith(code, user(unique("admin"), "ADMIN", null));
			DemoCodes.assertRefusedFor(again, "CODE_USED");
			assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user", Long.class)).isEqualTo(users + 1);
			assertThat(endOfTrail()).isEqualTo(end + 1);
		}
		finally {
			DemoCodes.forget("admin");
		}
	}

	/**
	 * A trader or a requester is added without the admin's code, and a code sent with them is not checked, so it is
	 * neither used up nor counted.
	 */
	@Test
	void aTraderOrARequesterIsAddedWithoutACode() {
		DemoCodes.forget("admin");
		try {
			String code = DemoCodes.current(demo, "admin");

			for (String role : List.of("TRADER", "REQUESTER")) {
				assertThat(addWith(null, user(unique("no-code"), role, null))).as(role).hasStatus(HttpStatus.CREATED);
				assertThat(addWith(DemoCodes.wrongLike(code), user(unique("no-code"), role, null))).as(role)
					.hasStatus(HttpStatus.CREATED);
				assertThat(addWith(code, user(unique("no-code"), role, null))).as(role).hasStatus(HttpStatus.CREATED);
			}

			// neither the wrong code nor the right one was looked at: the right one is still to be used
			assertThat(DemoCodes.stateOf("admin")).containsEntry("failures", 0).containsEntry("last_step", null);
			assertThat(addWith(code, user(unique("approver"), "APPROVER", 3))).hasStatus(HttpStatus.CREATED);
		}
		finally {
			DemoCodes.forget("admin");
		}
	}

	/**
	 * A user that cannot be added is refused for that before the code is looked at, so a right code is not used up and
	 * a wrong one is not counted.
	 */
	@Test
	void anApproverWhoCannotBeAddedTakesNoCode() {
		DemoCodes.forget("admin");
		try {
			String code = DemoCodes.current(demo, "admin");
			Map<String, Object> before = DemoCodes.stateOf("admin");

			for (String sent : List.of(code, DemoCodes.wrongLike(code))) {
				// a level that is not there, and a level for an admin
				assertThat(addWith(sent, user(unique("approver"), "APPROVER", 9))).hasStatus(HttpStatus.BAD_REQUEST);
				assertThat(addWith(sent, user(unique("admin"), "ADMIN", 1))).hasStatus(HttpStatus.BAD_REQUEST);
				// a body that is not valid
				assertThat(addWith(sent, body("Name", "UPPER", "upper@example.com", PHONE, "APPROVER", 3)))
					.hasStatus(HttpStatus.BAD_REQUEST);
				// a username that is taken
				MvcTestResult taken = addWith(sent, user("approver5", "APPROVER", 3));
				assertThat(taken).hasStatus(HttpStatus.CONFLICT);
				assertThat(taken).bodyJson().extractingPath("$.reason").isEqualTo("USERNAME_TAKEN");
			}

			assertThat(DemoCodes.stateOf("admin")).isEqualTo(before);
			assertThat(addWith(code, user(unique("approver"), "APPROVER", 3))).hasStatus(HttpStatus.CREATED);
		}
		finally {
			DemoCodes.forget("admin");
		}
	}

	@Test
	void everyoneButAnApproverIsAddedWithoutALevel() {
		for (String role : List.of("TRADER", "REQUESTER", "ADMIN")) {
			String username = unique(role.substring(0, 3).toLowerCase());

			MvcTestResult added = add("admin", user(username, role, null));

			assertThat(added).as(role).hasStatus(HttpStatus.CREATED);
			assertThat(added).bodyJson().extractingPath("$.user.role").isEqualTo(role);
			assertThat(added).bodyJson().extractingPath("$.user.approvalLevel").isNull();
			assertThat(added).bodyJson().extractingPath("$.user.ready").isEqualTo(true);
			assertThat(login(username, "demo")).as("login of %s", role).hasStatusOk();
			// five values: they have no level to begin with
			assertThat(changesOf(trailOf(read(added, "$.user.id")).getFirst())).as(role).hasSize(5);
			// an admin gives codes, as the demo admin does; nobody else has one
			assertThat(demo.as(username, mvc.get().uri("/api/auth/code/demo")))
				.as("the demo code of %s", role)
				.hasStatus(role.equals("ADMIN") ? HttpStatus.OK : HttpStatus.NOT_FOUND);
			if (role.equals("ADMIN")) {
				// one admin more than the test needs is one admin too many for the database it shares
				assertThat(demo.as("admin", mvc.post().uri(ADMIN_USERS + "/{id}/close", read(added, "$.user.id"))))
					.hasStatus(HttpStatus.NO_CONTENT);
			}
		}
	}

	@Test
	void theListShowsEveryoneByDisplayName() {
		String username = unique("listed");
		String id = read(add("admin", body("Aaa " + username, username, username + "@example.com", PHONE, "REQUESTER",
				null)), "$.user.id");

		MvcTestResult list = demo.as("admin", mvc.get().uri(ADMIN_USERS));

		assertThat(list).hasStatusOk();
		List<String> names = JsonPath.read(text(list), "$[*].displayName");
		assertThat(names).isSortedAccordingTo(TURKISH);
		assertThat(names).contains("Aaa " + username, "Deniz Yılmaz", "Umut Aydın");
		assertThat(list).bodyJson().extractingPath("$[?(@.id == '" + id + "')]").asArray().singleElement()
			.asInstanceOf(InstanceOfAssertFactories.MAP)
			.containsEntry("username", username)
			.containsEntry("email", username + "@example.com")
			.containsEntry("phoneNumber", PHONE)
			.containsEntry("role", "REQUESTER")
			.containsEntry("approvalLevel", null)
			.containsEntry("active", true)
			.containsEntry("ready", true);
		// the demo people are in it, with their levels, and everyone of them is ready
		assertThat(list).bodyJson().extractingPath("$[?(@.username == 'approver3')].approvalLevel").asArray()
			.containsExactly(3);
		assertThat(list).bodyJson().extractingPath("$[?(@.username == 'admin')].role").asArray().containsExactly("ADMIN");
		// and there is no password in any of it
		assertThat(list).bodyText().doesNotContain("password", "bcrypt");
	}

	@Test
	void theListFollowsTheTurkishAlphabet() {
		String mark = unique("alphabet");
		// the letters of the Turkish alphabet that are not among A to Z sit beside their neighbours, not after Z
		for (String name : List.of("Zeynep", "Şule", "Çağla", "Ömer", "İpek", "Ayşe", "Ümit", "Işık")) {
			String username = unique("tr");
			assertThat(add("admin", body(name + " " + mark, username, username + "@example.com", PHONE, "REQUESTER",
					null))).hasStatus(HttpStatus.CREATED);
		}

		List<String> names = JsonPath.read(text(demo.as("admin", mvc.get().uri(ADMIN_USERS))), "$[*].displayName");

		assertThat(names).isSortedAccordingTo(TURKISH);
		assertThat(names.stream().filter(name -> name.endsWith(" " + mark))
			.map(name -> name.substring(0, name.indexOf(' ')))).containsExactly("Ayşe", "Çağla", "Işık", "İpek", "Ömer",
					"Şule", "Ümit", "Zeynep");
	}

	// Changing

	@Test
	void anAdminChangesAUser() {
		String username = unique("changed");
		String id = read(add("admin", user(username, "APPROVER", 2)), "$.user.id");

		MvcTestResult changed = change("admin", id,
				changeBody("Added " + username, "new-" + username + "@example.com", PHONE, 3));

		assertThat(changed).hasStatusOk();
		assertThat(changed).bodyJson().extractingPath("$.id").isEqualTo(id);
		assertThat(changed).bodyJson().extractingPath("$.email").isEqualTo("new-" + username + "@example.com");
		assertThat(changed).bodyJson().extractingPath("$.approvalLevel").isEqualTo(3);
		assertThat(changed).bodyJson().extractingPath("$.username").isEqualTo(username);
		// the list and the login show it
		assertThat(login(username, "demo")).bodyJson().extractingPath("$.user.approvalLevel").isEqualTo(3);
		assertThat(demo.as("admin", mvc.get().uri(ADMIN_USERS)))
			.bodyJson().extractingPath("$[?(@.id == '" + id + "')].email").asArray()
			.containsExactly("new-" + username + "@example.com");

		// only the two values that changed, before and after, in the order the user has them
		Map<String, Object> entry = trailOf(id).getFirst();
		assertThat(entry).containsEntry("action", "USER_CHANGED")
			.containsEntry("actorId", "00000000-0000-0000-0000-000000000099")
			.containsEntry("title", "Added " + username);
		assertThat(changesOf(entry)).containsExactly(
				"email: " + username + "@example.com -> new-" + username + "@example.com", "approvalLevel: 2 -> 3");
	}

	@Test
	void everyValueOfAUserCanChange() {
		String username = unique("everything");
		String id = read(add("admin", user(username, "APPROVER", 1)), "$.user.id");

		assertThat(change("admin", id, changeBody("Someone Else", "else@example.com", "+905550000999", 3))).hasStatusOk();

		Map<String, Object> entry = trailOf(id).getFirst();
		// the entry is named for the user as they are now
		assertThat(entry).containsEntry("title", "Someone Else");
		assertThat(changesOf(entry)).containsExactly("displayName: Added " + username + " -> Someone Else",
				"email: " + username + "@example.com -> else@example.com", "phoneNumber: " + PHONE + " -> +905550000999",
				"approvalLevel: 1 -> 3");
	}

	@Test
	void savingAUserAsTheyAreRecordsNothing() {
		String username = unique("unchanged");
		String id = read(add("admin", user(username, "APPROVER", 2)), "$.user.id");
		long end = endOfTrail();

		MvcTestResult saved = change("admin", id, changeBody("Added " + username, username + "@example.com", PHONE, 2));

		assertThat(saved).hasStatusOk();
		assertThat(saved).bodyJson().extractingPath("$.approvalLevel").isEqualTo(2);
		assertThat(endOfTrail()).isEqualTo(end);
	}

	@Test
	void theUsernameAndRoleDoNotChange() {
		String username = unique("fixed");
		String id = read(add("admin", user(username, "APPROVER", 2)), "$.user.id");

		// a body that says otherwise: the values it is not about are not read
		MvcTestResult changed = change("admin", id, "{\"displayName\":\"Added " + username + "\",\"email\":\""
				+ username + "@example.com\",\"phoneNumber\":\"" + PHONE + "\",\"approvalLevel\":3,"
				+ "\"username\":\"somebody-else\",\"role\":\"ADMIN\"}");

		assertThat(changed).hasStatusOk();
		assertThat(changed).bodyJson().extractingPath("$.username").isEqualTo(username);
		assertThat(changed).bodyJson().extractingPath("$.role").isEqualTo("APPROVER");
		assertThat(jdbc.queryForMap("SELECT username, role FROM app_user WHERE id = ?::uuid", id))
			.containsEntry("username", username).containsEntry("role", "APPROVER");
		assertThat(login(username, "demo")).bodyJson().extractingPath("$.user.role").isEqualTo("APPROVER");
		assertThat(login("somebody-else", "demo")).hasStatus(HttpStatus.UNAUTHORIZED);
		// only the level changed, and neither value that was sent is in the trail
		assertThat(changesOf(trailOf(id).getFirst())).containsExactly("approvalLevel: 2 -> 3");
	}

	// Closing and reopening

	@Test
	void aClosedUserCannotLogIn() {
		String username = unique("closed");
		String id = read(add("admin", user(username, "TRADER", null)), "$.user.id");
		assertThat(login(username, "demo")).hasStatusOk();

		assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);

		assertThat(login(username, "demo")).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(demo.as("admin", mvc.get().uri(ADMIN_USERS)))
			.bodyJson().extractingPath("$[?(@.id == '" + id + "')].active").asArray().containsExactly(false);
		// the moment their earlier tokens stopped counting is there, for the next call to read
		assertThat(jdbc.queryForObject("SELECT credentials_changed_at IS NOT NULL FROM app_user WHERE id = ?::uuid",
				Boolean.class, id)).isTrue();

		// who, when, what: no values to record
		Map<String, Object> entry = trailOf(id).getFirst();
		assertThat(entry).containsEntry("action", "USER_CLOSED")
			.containsEntry("actorId", "00000000-0000-0000-0000-000000000099")
			.containsEntry("title", "Added " + username)
			.containsEntry("changes", List.of());
	}

	@Test
	void aClosedApproverIsNotEligibleForNewRequests() {
		String username = unique("away");
		String id = read(add("admin", user(username, "APPROVER", 3)), "$.user.id");

		assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);

		assertThat(demo.as("admin", mvc.get().uri("/api/approvals/{id}", requestOfNewOrder())))
			.bodyJson().extractingPath("$.eligibleApproverIds").asArray().doesNotContain(id);
	}

	@Test
	void aClosedUsersSessionEnds() {
		String username = unique("session");
		String id = read(add("admin", user(username, "TRADER", null)), "$.user.id");
		String token = read(login(username, "demo"), "$.accessToken");
		assertThat(get(token, "/api/orders")).hasStatusOk();

		assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);

		// the next call, not an hour later
		assertThat(get(token, "/api/orders")).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(get(token, "/api/auth/me")).hasStatus(HttpStatus.UNAUTHORIZED);
		// the live stream is not opened to it either
		assertThat(mvc.get().uri("/api/live").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.exchange(Duration.ofSeconds(3))).hasStatus(HttpStatus.UNAUTHORIZED);

		// reopening does not bring the session back: it ended with the closing
		assertThat(reopen("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(get(token, "/api/orders")).hasStatus(HttpStatus.UNAUTHORIZED);
		// and a login after it counts at once, also in the second of the closing
		String again = read(login(username, "demo"), "$.accessToken");
		assertThat(get(again, "/api/orders")).hasStatusOk();
	}

	@Test
	void aReopenedUserLogsInAgain() {
		String username = unique("reopened");
		String id = read(add("admin", user(username, "APPROVER", 3)), "$.user.id");
		assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(login(username, "demo")).hasStatus(HttpStatus.UNAUTHORIZED);

		assertThat(reopen("admin", id)).hasStatus(HttpStatus.NO_CONTENT);

		MvcTestResult login = login(username, "demo");
		assertThat(login).hasStatusOk();
		assertThat(login).bodyJson().extractingPath("$.user.role").isEqualTo("APPROVER");
		assertThat(demo.as("admin", mvc.get().uri(ADMIN_USERS)))
			.bodyJson().extractingPath("$[?(@.id == '" + id + "')].active").asArray().containsExactly(true);
		// their code is the one they had, and an approver is eligible again
		assertThat(demo.as("admin", mvc.get().uri("/api/approvals/{id}", requestOfNewOrder())))
			.bodyJson().extractingPath("$.eligibleApproverIds").asArray().contains(id);

		Map<String, Object> entry = trailOf(id).getFirst();
		assertThat(entry).containsEntry("action", "USER_REOPENED").containsEntry("changes", List.of())
			.containsEntry("title", "Added " + username);
		assertThat(trailOf(id)).extracting(e -> e.get("action"))
			.containsExactly("USER_REOPENED", "USER_CLOSED", "USER_ADDED");
	}

	/**
	 * A stolen password alone does not bring back an approver or an admin who was closed: opening their account again
	 * asks for the admin's one-time code. No code, or a blank one, is no attempt and is not counted; a wrong one is. A
	 * right code is used up, and the same code again is told as used. A trader is opened again without one.
	 */
	@Test
	void aClosedApproverOrAdminIsOpenedAgainOnlyWithTheAdminsCode() {
		String approver = read(add("admin", user(unique("closed-approver"), "APPROVER", 3)), "$.user.id");
		String admin = read(add("admin", user(unique("closed-admin"), "ADMIN", null)), "$.user.id");
		String trader = read(add("admin", user(unique("closed-trader"), "TRADER", null)), "$.user.id");
		for (String id : List.of(approver, admin, trader)) {
			assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
		}
		DemoCodes.forget("admin");
		try {
			String code = DemoCodes.current(demo, "admin");
			long end = endOfTrail();

			DemoCodes.assertRefusedFor(reopenWith(null, approver), "CODE_REFUSED");
			DemoCodes.assertRefusedFor(reopenWith(" ", admin), "CODE_REFUSED");
			assertThat(DemoCodes.stateOf("admin")).containsEntry("failures", 0).containsEntry("last_step", null);
			DemoCodes.assertRefusedFor(reopenWith(DemoCodes.wrongLike(code), approver), "CODE_REFUSED");
			assertThat(DemoCodes.stateOf("admin")).containsEntry("failures", 1);

			// they are closed still, and nothing was recorded
			assertThat(isOpen(approver)).isFalse();
			assertThat(isOpen(admin)).isFalse();
			assertThat(endOfTrail()).isEqualTo(end);

			// a trader needs no code
			assertThat(reopenWith(null, trader)).hasStatus(HttpStatus.NO_CONTENT);
			assertThat(isOpen(trader)).isTrue();

			assertThat(reopenWith(code, approver)).hasStatus(HttpStatus.NO_CONTENT);
			assertThat(isOpen(approver)).isTrue();
			// the code counted once; the admin stays closed, so the shared database has no more open admins than before
			DemoCodes.assertRefusedFor(reopenWith(code, admin), "CODE_USED");
			assertThat(isOpen(admin)).isFalse();
			assertThat(endOfTrail()).isEqualTo(end + 2);
		}
		finally {
			DemoCodes.forget("admin");
		}
	}

	/**
	 * An account that cannot be opened again is refused for that before the code is looked at, and one that is open
	 * already is left as it is without it: a right code is not used up, and a wrong one is not counted.
	 */
	@Test
	void anAccountThatCannotOrNeedNotBeOpenedTakesNoCode() {
		String open = read(add("admin", user(unique("open-approver"), "APPROVER", 3)), "$.user.id");
		String closed = read(add("admin", user(unique("closed-approver"), "APPROVER", 3)), "$.user.id");
		assertThat(close("admin", closed)).hasStatus(HttpStatus.NO_CONTENT);
		DemoCodes.forget("admin");
		try {
			String code = DemoCodes.current(demo, "admin");
			Map<String, Object> before = DemoCodes.stateOf("admin");
			long end = endOfTrail();

			for (String sent : List.of(code, DemoCodes.wrongLike(code))) {
				MvcTestResult demoAccount = reopenWith(sent, DemoUsers.APPROVER_LEVEL_5.toString());
				assertThat(demoAccount).hasStatus(HttpStatus.CONFLICT);
				assertThat(demoAccount).bodyJson().extractingPath("$.reason").isEqualTo("DEMO_DATA");
				assertThat(reopenWith(sent, UUID.randomUUID().toString())).hasStatus(HttpStatus.NOT_FOUND);
				assertThat(reopenWith(sent, open)).hasStatus(HttpStatus.NO_CONTENT);
			}

			assertThat(DemoCodes.stateOf("admin")).isEqualTo(before);
			assertThat(endOfTrail()).isEqualTo(end);
			assertThat(reopenWith(code, closed)).hasStatus(HttpStatus.NO_CONTENT);
			assertThat(isOpen(closed)).isTrue();
		}
		finally {
			DemoCodes.forget("admin");
		}
	}

	@Test
	void closingOrReopeningWhatIsAlreadySoChangesNothing() {
		String username = unique("twice");
		String id = read(add("admin", user(username, "TRADER", null)), "$.user.id");
		long end = endOfTrail();

		// open already
		assertThat(reopen("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(endOfTrail()).isEqualTo(end);

		assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
		end = endOfTrail();
		Object closedAt = jdbc.queryForObject("SELECT credentials_changed_at FROM app_user WHERE id = ?::uuid",
				Object.class, id);

		// closed already: no second entry, and the moment of the first closing stays
		assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(endOfTrail()).isEqualTo(end);
		assertThat(jdbc.queryForObject("SELECT credentials_changed_at FROM app_user WHERE id = ?::uuid", Object.class, id))
			.isEqualTo(closedAt);
	}

	@Test
	void anAdminCannotCloseThemselves() {
		// a second admin, so that the admin who asks is not the only one: it is the account that cannot be closed
		String username = unique("second-admin");
		String id = read(add("admin", user(username, "ADMIN", null)), "$.user.id");
		long end = endOfTrail();

		MvcTestResult refused = demo.as(username, mvc.post().uri(ADMIN_USERS + "/{id}/close", id));

		assertThat(refused).hasStatus(HttpStatus.CONFLICT);
		assertThat(refused).bodyJson().extractingPath("$.detail").isEqualTo("An admin cannot close their own account.");
		// the web app words a refusal itself, by this name, and not by the English of the detail
		assertThat(refused).bodyJson().extractingPath("$.reason").isEqualTo("OWN_ACCOUNT");
		assertThat(endOfTrail()).isEqualTo(end);
		assertThat(login(username, "demo")).hasStatusOk();
		assertThat(demo.as("admin", mvc.get().uri(ADMIN_USERS)))
			.bodyJson().extractingPath("$[?(@.id == '" + id + "')].active").asArray().containsExactly(true);

		// the other admin is closed by the demo admin, so the shared database is left with one
		assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
	}

	/**
	 * The accounts of the demo are shared by everyone who tries it, and one visitor could otherwise close approver5 or
	 * the admin for all the others. They stay as shipped while the demo data is on: no change, no closing, no opening.
	 * The people an admin adds are not the demo's, and are changed, closed and opened as ever. The demo is looked at
	 * before the account is, so what the body says of the level makes no difference.
	 */
	@Test
	void theDemoAccountsStayAsShipped() {
		long end = endOfTrail();

		for (UUID account : DemoUsers.ALL) {
			String id = account.toString();
			List<Supplier<MvcTestResult>> asks = List.of(
					() -> change("admin", id, changeBody("Someone Else", "else@example.com", PHONE, null)),
					() -> close("admin", id), () -> reopen("admin", id));
			for (Supplier<MvcTestResult> ask : asks) {
				MvcTestResult refused = ask.get();

				assertThat(refused).as("the demo account %s", id).hasStatus(HttpStatus.CONFLICT);
				assertThat(refused).bodyJson().extractingPath("$.detail")
					.isEqualTo("Not available with the demo data.");
				assertThat(refused).bodyJson().extractingPath("$.reason").isEqualTo("DEMO_DATA");
			}
		}

		// nothing was recorded, and they are as they were: open, with the details they started with, and logging in
		assertThat(endOfTrail()).isEqualTo(end);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE active AND id IN (%s)"
			.formatted(String.join(", ", Collections.nCopies(DemoUsers.ALL.size(), "?"))), Integer.class,
				DemoUsers.ALL.toArray())).isEqualTo(DemoUsers.ALL.size());
		assertThat(jdbc.queryForObject("SELECT email FROM app_user WHERE id = ?", String.class, DemoUsers.TRADER))
			.isEqualTo("trader@example.com");
		assertThat(login("approver5", "demo")).hasStatusOk();
		assertThat(login("admin", "demo")).hasStatusOk();

		// a person who was added is not a demo account
		String id = read(add("admin", user(unique("added"), "TRADER", null)), "$.user.id");
		assertThat(change("admin", id, changeBody("Someone Else", "else@example.com", PHONE, null))).hasStatusOk();
		assertThat(close("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
		assertThat(reopen("admin", id)).hasStatus(HttpStatus.NO_CONTENT);
	}

	/**
	 * The screen offers nothing to do to the demo's own accounts, which would only be refused, so every row says whether
	 * it is one: the accounts of {@link DemoUsers}, while the demo data is on, and nobody an admin adds. The answers that
	 * give one user say it too. RealModeTests has the other side: nobody is the demo's without the demo data.
	 */
	@Test
	void theDemosOwnAccountsSayTheyAre() {
		MvcTestResult added = add("admin", user(unique("not-demo"), "TRADER", null));
		String id = read(added, "$.user.id");

		MvcTestResult list = demo.as("admin", mvc.get().uri(ADMIN_USERS));

		assertThat(list).bodyJson().extractingPath("$[?(@.demo == true)].id").asArray()
			.containsExactlyInAnyOrderElementsOf(DemoUsers.ALL.stream().map(UUID::toString).toList());
		assertThat(list).bodyJson().extractingPath("$[?(@.id == '" + id + "')].demo").asArray().containsExactly(false);
		// the person who was added, in the answers that give them
		assertThat(added).bodyJson().extractingPath("$.user.demo").isEqualTo(false);
		MvcTestResult changed = change("admin", id, changeBody("Someone Else", "else@example.com", PHONE, null));
		assertThat(changed).hasStatusOk();
		assertThat(changed).bodyJson().extractingPath("$.demo").isEqualTo(false);
	}

	@Test
	void anUnknownUserIsNotFound() {
		String nobody = UUID.randomUUID().toString();
		long end = endOfTrail();

		for (MvcTestResult answer : List.of(change("admin", nobody, changeBody("Nobody", "nobody@example.com", PHONE, null)),
				close("admin", nobody), reopen("admin", nobody))) {
			assertThat(answer).hasStatus(HttpStatus.NOT_FOUND);
			assertThat(answer).bodyJson().extractingPath("$.detail").isEqualTo("No user with id " + nobody);
		}
		assertThat(endOfTrail()).isEqualTo(end);
	}

	@Test
	void aTokenOfSomeoneWhoDoesNotExistIsRefused() {
		// signed with the key of the application, and for a person nobody has added
		String token = tokenOf(UUID.randomUUID(), Instant.now());

		assertThat(get(token, "/api/auth/me")).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(get(token, "/api/orders")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	// What is refused

	@Test
	void limitsAreChecked() {
		String free = unique("limits");
		long users = jdbc.queryForObject("SELECT count(*) FROM app_user", Long.class);
		long end = endOfTrail();

		List<String> refused = List.of(
				// the username: 3 to 32 of lower-case letters, digits, dots, underscores and hyphens
				body("Name", "ab", free + "@example.com", PHONE, "TRADER", null),
				body("Name", "UPPER-" + free, free + "@example.com", PHONE, "TRADER", null),
				body("Name", "has space", free + "@example.com", PHONE, "TRADER", null),
				body("Name", "x".repeat(33), free + "@example.com", PHONE, "TRADER", null),
				body("Name", "", free + "@example.com", PHONE, "TRADER", null),
				// the e-mail address
				body("Name", free, "not-an-email", PHONE, "TRADER", null),
				body("Name", free, "a..b@example.com", PHONE, "TRADER", null),
				body("Name", free, "ada@-example.com", PHONE, "TRADER", null),
				body("Name", free, "ada@localhost", PHONE, "TRADER", null),
				body("Name", free, "a".repeat(120) + "@example.com", PHONE, "TRADER", null),
				body("Name", free, "", PHONE, "TRADER", null),
				// the phone number, in the international form
				body("Name", free, free + "@example.com", "05551234567", "TRADER", null),
				body("Name", free, free + "@example.com", "+90 555 123 45 67", "TRADER", null),
				body("Name", free, free + "@example.com", "", "TRADER", null),
				// the name: there, at most 80 characters, and no NUL, which PostgreSQL takes in no text
				body("", free, free + "@example.com", PHONE, "TRADER", null),
				body("   ", free, free + "@example.com", PHONE, "TRADER", null),
				body("n".repeat(81), free, free + "@example.com", PHONE, "TRADER", null),
				body("Ada\\u0000Lovelace", free, free + "@example.com", PHONE, "TRADER", null),
				// the role
				body("Name", free, free + "@example.com", PHONE, null, null),
				body("Name", free, free + "@example.com", PHONE, "BOSS", null),
				// an approver has a level from 1 to the highest there is, and nobody else has one
				body("Name", free, free + "@example.com", PHONE, "APPROVER", null),
				body("Name", free, free + "@example.com", PHONE, "APPROVER", 0),
				body("Name", free, free + "@example.com", PHONE, "APPROVER", -1),
				body("Name", free, free + "@example.com", PHONE, "APPROVER", 6),
				body("Name", free, free + "@example.com", PHONE, "APPROVER", 9),
				body("Name", free, free + "@example.com", PHONE, "TRADER", 3),
				body("Name", free, free + "@example.com", PHONE, "REQUESTER", 1),
				body("Name", free, free + "@example.com", PHONE, "ADMIN", 1));
		for (String body : refused) {
			assertThat(add("admin", body)).as(body).hasStatus(HttpStatus.BAD_REQUEST);
		}
		assertThat(demo.as("admin", mvc.post().uri(ADMIN_USERS).contentType(MediaType.APPLICATION_JSON).content("{}")))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(demo.as("admin", mvc.post().uri(ADMIN_USERS))).hasStatus(HttpStatus.BAD_REQUEST);

		// nothing was made, and nothing was recorded
		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user", Long.class)).isEqualTo(users);
		assertThat(endOfTrail()).isEqualTo(end);

		// a username that is taken: a demo one, and one that was just added
		MvcTestResult takenByTheDemo = add("admin", user("trader", "TRADER", null));
		assertThat(takenByTheDemo).hasStatus(HttpStatus.CONFLICT);
		assertThat(takenByTheDemo).bodyJson().extractingPath("$.reason").isEqualTo("USERNAME_TAKEN");
		assertThat(add("admin", user(free, "TRADER", null))).hasStatus(HttpStatus.CREATED);
		MvcTestResult taken = add("admin", user(free, "TRADER", null));
		assertThat(taken).hasStatus(HttpStatus.CONFLICT);
		assertThat(taken).bodyJson().extractingPath("$.detail").isEqualTo("This username is taken.");
		assertThat(taken).bodyJson().extractingPath("$.reason").isEqualTo("USERNAME_TAKEN");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user", Long.class)).isEqualTo(users + 1);
		assertThat(endOfTrail()).isEqualTo(end + 1);
	}

	/**
	 * A username that is taken is told from the other unique key of the table by name: the id's and the username's are
	 * the two there are. A third one is a decision for it, and this is where that is found out.
	 */
	@Test
	void theTableHasTheUniqueKeysThatTheAdministrationKnows() {
		assertThat(jdbc.queryForList("SELECT conname FROM pg_constraint WHERE conrelid = 'app_user'::regclass "
				+ "AND contype IN ('p', 'u')", String.class))
			.containsExactlyInAnyOrder("app_user_pkey", "app_user_username_key");
	}

	/**
	 * The levels of an approver are the lowest one to the highest one there is. The database is shared, and an approver
	 * of level 4 or 5 would change how many approvals the requests of the tests after this one need, so the approvers
	 * here are rolled back.
	 */
	@Test
	@Transactional
	void theLowestAndTheHighestLevelAreAllowed() {
		for (int level : List.of(1, 2, 3, 4, 5)) {
			UserAdminView added = administration.add(DemoUsers.ADMIN, new NewUser("Level " + level, unique("level"),
					"level@example.com", PHONE, Role.APPROVER, level)).user();

			assertThat(added.approvalLevel()).isEqualTo(level);
		}
		for (int level : List.of(0, -1, 6, 9)) {
			assertThatThrownBy(() -> administration.add(DemoUsers.ADMIN, new NewUser("Level " + level, unique("level"),
					"level@example.com", PHONE, Role.APPROVER, level)))
				.isInstanceOf(IllegalArgumentException.class).hasMessage("An approver needs a level from 1 to 5.");
		}
	}

	@Test
	void changesAreChecked() {
		String username = unique("limited");
		String approver = read(add("admin", user(username, "APPROVER", 2)), "$.user.id");
		String trader = read(add("admin", user(username + "-t", "TRADER", null)), "$.user.id");
		long end = endOfTrail();

		List<String> refusedForAnApprover = List.of(
				changeBody("Name", "not-an-email", PHONE, 2), changeBody("Name", "a..b@example.com", PHONE, 2),
				changeBody("Name", "ada@example.com", "05551234567", 2), changeBody("", "ada@example.com", PHONE, 2),
				changeBody("n".repeat(81), "ada@example.com", PHONE, 2),
				changeBody("Ada\\u0000Lovelace", "ada@example.com", PHONE, 2),
				// the approver keeps a level, from 1 to the highest there is
				changeBody("Name", "ada@example.com", PHONE, null), changeBody("Name", "ada@example.com", PHONE, 0),
				changeBody("Name", "ada@example.com", PHONE, 6), changeBody("Name", "ada@example.com", PHONE, 9),
				"{}");
		for (String body : refusedForAnApprover) {
			assertThat(change("admin", approver, body)).as(body).hasStatus(HttpStatus.BAD_REQUEST);
		}
		// and nobody else gets one
		assertThat(change("admin", trader, changeBody("Name", "ada@example.com", PHONE, 3)))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(change("admin", approver, "not json")).hasStatus(HttpStatus.BAD_REQUEST);

		assertThat(endOfTrail()).isEqualTo(end);
		assertThat(jdbc.queryForMap("SELECT email, approval_level FROM app_user WHERE id = ?::uuid", approver))
			.containsEntry("email", username + "@example.com").containsEntry("approval_level", 2);
	}

	@Test
	void resetsNeedRealUse() {
		String username = unique("reset");
		String id = read(add("admin", user(username, "APPROVER", 2)), "$.user.id");
		long end = endOfTrail();
		String hash = jdbc.queryForObject("SELECT password_hash FROM app_user WHERE id = ?::uuid", String.class, id);

		DemoCodes.forget("admin");
		String code = DemoCodes.current(demo, "admin");
		Map<String, Object> codeBefore = DemoCodes.stateOf("admin");

		// the demo people share their passwords and their codes: nobody may take them from the others. That is said
		// before the admin's code is looked at: with no code, a wrong one or the right one
		for (String reset : List.of("reset-password", "reset-code")) {
			for (String sent : Arrays.asList(null, DemoCodes.wrongLike(code), code)) {
				var request = mvc.post().uri(ADMIN_USERS + "/{id}/" + reset, id);
				MvcTestResult refused = demo.as("admin", sent == null ? request : request.header(DemoCodes.HEADER, sent));

				assertThat(refused).as(reset).hasStatus(HttpStatus.CONFLICT);
				assertThat(refused).bodyJson().extractingPath("$.detail").isEqualTo("Not available with the demo data.");
				assertThat(refused).bodyJson().extractingPath("$.reason").isEqualTo("DEMO_DATA");
			}
		}

		assertThat(DemoCodes.stateOf("admin")).isEqualTo(codeBefore);
		assertThat(endOfTrail()).isEqualTo(end);
		assertThat(jdbc.queryForObject("SELECT password_hash FROM app_user WHERE id = ?::uuid", String.class, id))
			.isEqualTo(hash);
		// they log in as before, with the code they had
		String token = read(login(username, "demo"), "$.accessToken");
		assertThat(get(token, "/api/auth/code/demo")).hasStatusOk();
	}

	@Test
	void onlyAdminsManageUsers() {
		// the id of a user who is there: whoever is refused is refused before anyone looks for it
		String someone = DemoUsers.TRADER.toString();
		long users = jdbc.queryForObject("SELECT count(*) FROM app_user", Long.class);
		long end = endOfTrail();

		for (String caller : List.of("approver5", "trader", "requester")) {
			assertThat(demo.as(caller, mvc.get().uri(ADMIN_USERS))).as("list by %s", caller)
				.hasStatus(HttpStatus.FORBIDDEN);
			assertThat(demo.as(caller, mvc.post().uri(ADMIN_USERS).contentType(MediaType.APPLICATION_JSON)
				.content(user(unique("forbidden"), "TRADER", null)))).as("add by %s", caller)
				.hasStatus(HttpStatus.FORBIDDEN);
			assertThat(demo.as(caller, mvc.put().uri(ADMIN_USERS + "/{id}", someone).contentType(MediaType.APPLICATION_JSON)
				.content(changeBody("Name", "ada@example.com", PHONE, null)))).as("change by %s", caller)
				.hasStatus(HttpStatus.FORBIDDEN);
			for (String action : List.of("close", "reopen", "reset-password", "reset-code")) {
				assertThat(demo.as(caller, mvc.post().uri(ADMIN_USERS + "/{id}/" + action, someone)))
					.as("%s by %s", action, caller).hasStatus(HttpStatus.FORBIDDEN);
			}
		}
		// and nobody without a token
		assertThat(mvc.get().uri(ADMIN_USERS)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(mvc.post().uri(ADMIN_USERS + "/{id}/close", someone)).hasStatus(HttpStatus.UNAUTHORIZED);

		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user", Long.class)).isEqualTo(users);
		assertThat(endOfTrail()).isEqualTo(end);
		assertThat(login("trader", "demo")).hasStatusOk();
	}

	// Whoever else is changing

	/**
	 * Whoever asks, the last active admin is not closed. The database is shared and holds more admins than the demo's
	 * as the tests go on, so for the length of this test every admin there is is away: it is rolled back, and so is
	 * that. Then the admins are the ones the test adds, since the demo's own are not for closing. The admin who asks is
	 * no admin of the database, which no request of an admin can be but through a race: what is looked at here is the
	 * count.
	 */
	@Test
	@Transactional
	void theLastActiveAdminCannotBeClosed() {
		jdbc.update("UPDATE app_user SET active = FALSE WHERE role = 'ADMIN'");
		UUID first = anAdminAdded();

		assertThatThrownBy(() -> administration.close(UUID.randomUUID(), first))
			.isInstanceOfSatisfying(UserRefused.class,
					refused -> assertThat(refused.reason()).isEqualTo(UserRefused.Reason.LAST_ADMIN))
			.hasMessage("The last active admin cannot be closed.");
		assertThat(jdbc.queryForObject("SELECT active FROM app_user WHERE id = ?", Boolean.class, first)).isTrue();

		// with a second admin the first can be closed, and then the second is the last
		UUID second = anAdminAdded();
		administration.close(second, first);
		assertThat(jdbc.queryForObject("SELECT active FROM app_user WHERE id = ?", Boolean.class, first)).isFalse();
		assertThatThrownBy(() -> administration.close(UUID.randomUUID(), second)).isInstanceOfSatisfying(UserRefused.class,
				refused -> assertThat(refused.reason()).isEqualTo(UserRefused.Reason.LAST_ADMIN));
	}

	private UUID anAdminAdded() {
		return administration.add(DemoUsers.ADMIN,
				new NewUser("An admin", unique("admin"), "admin@example.com", PHONE, Role.ADMIN, null)).user().id();
	}

	/**
	 * Two admins change the same user at the same moment: the first commits only once the second is waiting behind it,
	 * so the two overlap every time. The second then replaces what the first made, not what the first replaced, and the
	 * trail says so.
	 */
	@Test
	void concurrentChangesRecordWhatEachOneReplaced() throws Exception {
		String username = unique("raced");
		String id = read(add("admin", user(username, "TRADER", null)), "$.user.id");
		UUID user = UUID.fromString(id);
		UserChange toFirst = new UserChange("Added " + username, "first@example.com", PHONE, null);
		UserChange toSecond = new UserChange("Added " + username, "second@example.com", PHONE, null);
		List<Future<UserAdminView>> second = new ArrayList<>();
		try (ExecutorService admins = Executors.newSingleThreadExecutor()) {
			transactions.executeWithoutResult(first -> {
				administration.change(DemoUsers.ADMIN, user, toFirst);
				second.add(admins.submit(() -> administration.change(DemoUsers.ADMIN, user, toSecond)));
				awaitAWaiterBehindThisTransaction(jdbc);
			});
			assertThat(second.getFirst().get(30, TimeUnit.SECONDS).email()).isEqualTo("second@example.com");
		}

		// the latest entry is the second change, and the one before it the first: the second replaced what the first made
		List<Map<String, Object>> trail = trailOf(id);
		assertThat(trail).extracting(entry -> entry.get("action")).containsExactly("USER_CHANGED", "USER_CHANGED",
				"USER_ADDED");
		assertThat(changesOf(trail.get(0))).containsExactly("email: first@example.com -> second@example.com");
		assertThat(changesOf(trail.get(1))).containsExactly("email: " + username + "@example.com -> first@example.com");
	}

	/**
	 * Two admins add the same username at the same moment: one of them is told it is taken, not that it went wrong. The
	 * database refuses the loser's statement, and Hibernate logs that with its whole message: this test leaves that out
	 * of the log of the run, where it would read as a failure, and the application does not.
	 */
	@Test
	void aUsernameTakenAtTheSameMomentIsRefused() throws Exception {
		String username = unique("twice");
		NewUser body = new NewUser("Added " + username, username, username + "@example.com", PHONE, Role.TRADER, null);
		List<Future<UserAdministration.AddedUser>> second = new ArrayList<>();
		LoggingSystem logging = LoggingSystem.get(getClass().getClassLoader());
		logging.setLogLevel(HIBERNATE_JDBC_ERRORS, LogLevel.OFF);
		try (ExecutorService admins = Executors.newSingleThreadExecutor()) {
			transactions.executeWithoutResult(first -> {
				administration.add(DemoUsers.ADMIN, body);
				// it found the username free: it was not there yet, and waits for the first to be committed
				second.add(admins.submit(() -> administration.add(DemoUsers.ADMIN, body)));
				awaitAWaiterBehindThisTransaction(jdbc);
			});
			assertThatThrownBy(() -> second.getFirst().get(30, TimeUnit.SECONDS)).hasCauseInstanceOf(UserRefused.class)
				.cause().hasMessage("This username is taken.")
				.isInstanceOfSatisfying(UserRefused.class,
						refused -> assertThat(refused.reason()).isEqualTo(UserRefused.Reason.USERNAME_TAKEN));
		}
		finally {
			logging.setLogLevel(HIBERNATE_JDBC_ERRORS, null);
		}

		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE username = ?", Integer.class, username))
			.isOne();
		assertThat(trailOf(jdbc.queryForObject("SELECT id::text FROM app_user WHERE username = ?", String.class,
				username))).hasSize(1);
	}

	/**
	 * A person's own password change reads the account and writes it a moment later, in a transaction of its own. An admin
	 * who closes the account in between is not undone by it: it writes the password and what goes with it, and nothing
	 * it only read.
	 */
	@Test
	void aStaleCopyOfAUserDoesNotOpenTheirAccountAgain() {
		String id = read(add("admin", user(unique("stale"), "TRADER", null)), "$.user.id");
		TransactionTemplate theirs = new TransactionTemplate(transactionManager);
		theirs.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

		transactions.executeWithoutResult(mine -> {
			// read while the account is open ...
			AppUser person = users.findById(UUID.fromString(id)).orElseThrow();
			// ... closed by an admin in between ...
			theirs.executeWithoutResult(admin -> administration.close(DemoUsers.ADMIN, UUID.fromString(id)));
			// ... and written afterwards, as a person who chooses their password does
			person.choosePassword("{noop}a-password-of-my-own", Instant.now());
		});

		assertThat(jdbc.queryForObject("SELECT active FROM app_user WHERE id = ?::uuid", Boolean.class, id)).isFalse();
		assertThat(jdbc.queryForObject("SELECT password_hash FROM app_user WHERE id = ?::uuid", String.class, id))
			.isEqualTo("{noop}a-password-of-my-own");
	}

	// What the tests do as a person does

	/** Adds a user as the admin does, with the code the demo shows them, which an approver or an admin asks for. */
	private MvcTestResult add(String admin, String body) {
		return demo.withCode(admin, mvc.post().uri(ADMIN_USERS).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	/** Adds a user as the demo admin, with {@code code} in the header, or without the header when it is null. */
	private MvcTestResult addWith(String code, String body) {
		var request = mvc.post().uri(ADMIN_USERS).contentType(MediaType.APPLICATION_JSON).content(body);
		return demo.as("admin", code == null ? request : request.header(DemoCodes.HEADER, code));
	}

	private MvcTestResult change(String admin, String id, String body) {
		return demo.as(admin, mvc.put().uri(ADMIN_USERS + "/{id}", id).contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	private MvcTestResult close(String admin, String id) {
		return demo.as(admin, mvc.post().uri(ADMIN_USERS + "/{id}/close", id));
	}

	/** Opens an account again as the admin does, with the code the demo shows them, which an approver's asks for. */
	private MvcTestResult reopen(String admin, String id) {
		return demo.withCode(admin, mvc.post().uri(ADMIN_USERS + "/{id}/reopen", id));
	}

	/** Opens an account again as the demo admin, with {@code code} in the header, or without it when it is null. */
	private MvcTestResult reopenWith(String code, String id) {
		var request = mvc.post().uri(ADMIN_USERS + "/{id}/reopen", id);
		return demo.as("admin", code == null ? request : request.header(DemoCodes.HEADER, code));
	}

	/** Whether the account is open, as the database has it. */
	private boolean isOpen(String id) {
		return jdbc.queryForObject("SELECT active FROM app_user WHERE id = ?::uuid", Boolean.class, id);
	}

	private MvcTestResult login(String username, String password) {
		return mvc.post().uri("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}").exchange();
	}

	private MvcTestResult get(String token, String uri) {
		return mvc.get().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange();
	}

	/** A trader's order of 60,000 TL, and the approval request it waits under, as an admin finds it. */
	private String requestOfNewOrder() {
		String orderId = read(demo.as("trader", mvc.post().uri("/api/orders").contentType(MediaType.APPLICATION_JSON)
			.content(LEVEL_3_ORDER)), "$.id");
		return read(demo.as("admin", mvc.get().uri("/api/orders/{id}", orderId)), "$.approvalRequestId");
	}

	/** A token that the application signed for the person, issued at {@code issuedAt}, with a role. */
	private String tokenOf(UUID person, Instant issuedAt) {
		return TestTokens.signed(jwtEncoder, person, issuedAt, Map.of("roles", List.of("TRADER")));
	}

	// The audit trail

	/** The entries of the trail about one user, the latest first. */
	private List<Map<String, Object>> trailOf(String userId) {
		MvcTestResult trail = demo.as("admin", mvc.get().uri("/api/audit?limit=200"));
		assertThat(trail).hasStatusOk();
		return JsonPath.read(text(trail), "$[?(@.subject.type == 'user' && @.subject.id == '" + userId + "')]");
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

	private static String user(String username, String role, Integer level) {
		return body("Added " + username, username, username + "@example.com", PHONE, role, level);
	}

	/** The body of an added user. A role of null is sent as null, a level of null too. */
	private static String body(String displayName, String username, String email, String phone, String role,
			Integer level) {
		return "{\"displayName\":\"" + displayName + "\",\"username\":\"" + username + "\",\"email\":\"" + email
				+ "\",\"phoneNumber\":\"" + phone + "\",\"role\":" + (role == null ? "null" : "\"" + role + "\"")
				+ ",\"approvalLevel\":" + level + "}";
	}

	private static String changeBody(String displayName, String email, String phone, Integer level) {
		return "{\"displayName\":\"" + displayName + "\",\"email\":\"" + email + "\",\"phoneNumber\":\"" + phone
				+ "\",\"approvalLevel\":" + level + "}";
	}

	private static String unique(String prefix) {
		return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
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

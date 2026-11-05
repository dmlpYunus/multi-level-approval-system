package io.github.dmlpyunus.approvalsystem.identity;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration.KAFKA;
import static io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration.POSTGRES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assumptions.assumeThat;

import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.PathNotFoundException;
import io.github.dmlpyunus.approvalsystem.ApprovalSystemApplication;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.CodeVerdict;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * Real use, without the demo data: the first admin comes from the environment, and people choose a password of their
 * own and link their phone at their first login. Runs against a database of its own, empty and migrated, because the
 * other tests share one that holds the demo people.
 * <p>
 * The first admin is the first admin of the database: only {@link #theFirstAdminComesFromTheEnvironment} logs in as
 * them. Everyone else in these tests is saved through the repository, as an admin's new user will be, and with a
 * one-time password when they have steps to take.
 */
@SpringBootTest(properties = { "app.demo.enabled=false", "app.security.jwt-secret=" + RealModeTests.JWT_SECRET,
		"app.security.encryption-key=" + RealModeTests.ENCRYPTION_KEY,
		"app.first-admin.username=" + RealModeTests.ADMIN_USERNAME,
		"app.first-admin.password=" + RealModeTests.ADMIN_PASSWORD, "app.first-admin.name=" + RealModeTests.ADMIN_NAME,
		"app.first-admin.email=" + RealModeTests.ADMIN_EMAIL, "app.first-admin.phone=" + RealModeTests.ADMIN_PHONE })
@AutoConfigureMockMvc
class RealModeTests {

	/** Neither is the development value, which the backend refuses without the demo data. */
	static final String JWT_SECRET = "36EqbV-XYNzOo2kkUudCqThupznNCRId0S18rGpYO1bfWQ-7O9FYn9_DHzQvmCS4";
	static final String ENCRYPTION_KEY = "YY0J020V+SeMdHCwfqcmTNqrbxH3wNXPbJu1yI7n1r0=";

	static final String ADMIN_USERNAME = "first.admin";
	static final String ADMIN_PASSWORD = "the-first-password";
	static final String ADMIN_NAME = "Ada Admin";
	static final String ADMIN_EMAIL = "ada@example.com";
	static final String ADMIN_PHONE = "+905550000100";

	/** What an admin hands a new person: the password they must replace at their first login. */
	static final String ONE_TIME_PASSWORD = "one-time-password";

	/** The password the people in these tests choose for themselves. */
	static final String OWN_PASSWORD = "a-password-of-my-own";

	/** The fields of a problem, which every refusal of a value is made of. */
	static final String[] PROBLEM_FIELDS = { "detail", "instance", "status", "title" };

	static final String FIVE_VARIABLES = "ADMIN_USERNAME, ADMIN_PASSWORD, ADMIN_NAME, ADMIN_EMAIL and ADMIN_PHONE";

	/** What the application says to a database that ran with the demo data, started without it. */
	static final String DEMO_DATABASE = "This database holds the demo data. Without the demo data, use an empty database.";

	/** What the application says to a database that is in real use, started with the demo data. */
	static final String REAL_DATABASE = "This database is in real use. Start it without the demo data (DEMO_DATA=false).";

	static final String DATABASE = newDatabase();

	/**
	 * The shared PostgreSQL and Kafka, with this test's database in place of the shared one. TestcontainersConfiguration
	 * is not imported: its properties come after these and would put the context back on the shared database.
	 */
	@DynamicPropertySource
	static void containers(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", () -> urlOf(DATABASE));
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
		registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
	}

	@Autowired MockMvcTester mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired AppUserRepository users;
	@Autowired OneTimeCodes codes;
	@Autowired PasswordEncoder passwords;
	@Autowired ApprovalService approvals;
	@Autowired JwtDecoder jwtDecoder;
	@Autowired FirstAdmin firstAdmin;

	// The first admin

	@Test
	void theTestsRunOnTheirOwnEmptyDatabase() {
		// not the one the other tests share, where the demo people are
		assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).isEqualTo(DATABASE);
	}

	@Test
	void theFirstAdminComesFromTheEnvironment() {
		// the admin exists once, with a password that is kept hashed, and has a password to choose
		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE username = ?", Integer.class, ADMIN_USERNAME))
			.isOne();
		assertThat(jdbc.queryForMap("""
				SELECT display_name, email, phone_number, role, active, password_change_required, password_hash
				FROM app_user WHERE username = ?""", ADMIN_USERNAME))
			.containsEntry("display_name", ADMIN_NAME)
			.containsEntry("email", ADMIN_EMAIL)
			.containsEntry("phone_number", ADMIN_PHONE)
			.containsEntry("role", "ADMIN")
			.containsEntry("active", true)
			.containsEntry("password_change_required", true)
			.hasEntrySatisfying("password_hash", hash -> assertThat(hash).asString().startsWith("{bcrypt}$2"));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE role = 'ADMIN'", Integer.class)).isOne();

		// the first login: a password of their own comes first, and the token opens no admin screen
		MvcTestResult login = login(ADMIN_USERNAME, ADMIN_PASSWORD);
		assertThat(login).hasStatusOk();
		assertThat(login).bodyJson().extractingPath("$.setup").isEqualTo("PASSWORD");
		assertThat(login).bodyJson().extractingPath("$.tokenType").isEqualTo("Bearer");
		assertThat(login).bodyJson().extractingPath("$.user.username").isEqualTo(ADMIN_USERNAME);
		assertThat(login).bodyJson().extractingPath("$.user.role").isEqualTo("ADMIN");
		String passwordToken = read(login, "$.accessToken");
		assertThat(get(passwordToken, "/api/approvals?status=PENDING_APPROVAL")).hasStatus(HttpStatus.FORBIDDEN);

		// then the phone
		MvcTestResult chosen = post(passwordToken, "/api/auth/password", passwordChange(ADMIN_PASSWORD, OWN_PASSWORD));
		assertThat(chosen).hasStatusOk();
		assertThat(chosen).bodyJson().extractingPath("$.setup").isEqualTo("CODE");
		assertThat(chosen).bodyJson().extractingPath("$.user.username").isEqualTo(ADMIN_USERNAME);
		String codeToken = read(chosen, "$.accessToken");
		assertThat(get(codeToken, "/api/approvals?status=PENDING_APPROVAL")).hasStatus(HttpStatus.FORBIDDEN);

		MvcTestResult started = post(codeToken, "/api/auth/code/setup", null);
		assertThat(started).hasStatusOk();
		// a key is not kept by a browser or a proxy
		assertThat(started.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
		String key = read(started, "$.key");
		String uri = read(started, "$.uri");
		// the key in groups of four, to type; the link carries the same secret, and what a code is worked out with
		assertThat(key).matches("([A-Z2-7]{4} ){7}[A-Z2-7]{4}");
		assertThat(uri).isEqualTo("otpauth://totp/Multi-Level%20Approval%20System:" + ADMIN_USERNAME + "?secret="
				+ key.replace(" ", "") + "&issuer=Multi-Level%20Approval%20System&algorithm=SHA1&digits=6&period=30");
		assertThat(codes.linked(userIdOf(ADMIN_USERNAME))).isFalse();

		// a code worked out from the key, as the phone does, links it and opens the roles
		MvcTestResult confirmed = post(codeToken, "/api/auth/code/confirm", codeBody(codeFor(key)));
		assertThat(confirmed).hasStatusOk();
		assertThat(confirmed).bodyJson().doesNotHavePath("$.setup");
		assertThat(confirmed).bodyJson().extractingPath("$.user.role").isEqualTo("ADMIN");
		assertThat(codes.linked(userIdOf(ADMIN_USERNAME))).isTrue();
		assertThat(get(read(confirmed, "$.accessToken"), "/api/approvals?status=PENDING_APPROVAL")).hasStatusOk();

		// from now on the admin logs in with their own password and gets their roles at once
		assertThat(login(ADMIN_USERNAME, ADMIN_PASSWORD)).hasStatus(HttpStatus.UNAUTHORIZED);
		MvcTestResult again = login(ADMIN_USERNAME, OWN_PASSWORD);
		assertThat(again).hasStatusOk();
		assertThat(again).bodyJson().doesNotHavePath("$.setup");
		assertThat(get(read(again, "$.accessToken"), "/api/approvals?status=PENDING_APPROVAL")).hasStatusOk();
		assertThat(jdbc.queryForObject("SELECT password_change_required FROM app_user WHERE username = ?", Boolean.class,
				ADMIN_USERNAME)).isFalse();
	}

	@Test
	void aRestartCreatesNoSecondAdmin() {
		String hash = passwordHashOf(ADMIN_USERNAME);

		firstAdmin.run(new DefaultApplicationArguments());
		firstAdmin.run(new DefaultApplicationArguments());

		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE role = 'ADMIN'", Integer.class)).isOne();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE username = ?", Integer.class, ADMIN_USERNAME))
			.isOne();
		assertThat(passwordHashOf(ADMIN_USERNAME)).isEqualTo(hash);
	}

	@Test
	void aRestartWithoutTheVariablesStartsFineOnceThereIsAnAdmin() {
		// the variables may be taken out of the environment after the first start
		FirstAdmin withoutValues = new FirstAdmin(users, passwords, "", "", "", "", "");

		withoutValues.run(new DefaultApplicationArguments());

		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE role = 'ADMIN'", Integer.class)).isOne();
	}

	@Test
	void withoutTheVariablesStartupFails() {
		assertThat(startupFailure(newDatabase(), withoutDemo("", "", "", "", ""))).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining(FIVE_VARIABLES);
	}

	@Test
	void aPasswordTheHashCannotTakeFailsStartup() {
		// 100 characters is more than 72 bytes: the application says so, and names the variables, and does not leave it
		// to the library that would refuse the password to say it
		assertThat(startupFailure(newDatabase(), withoutDemo(ADMIN_USERNAME, "p".repeat(100), ADMIN_NAME, ADMIN_EMAIL,
				ADMIN_PHONE)))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining(FIVE_VARIABLES)
			.hasMessageContaining("the password must have at least 10 characters and at most 72 bytes in UTF-8")
			.hasMessageNotContaining("cannot be more than");
	}

	@Test
	void aDemoDatabaseIsRefusedWithoutTheDemoData() {
		// a database that ran with the demo data: its accounts have passwords that are written in the README
		String database = newDatabase();
		JdbcTemplate demo = migrated(database);
		insertDemoAccount(demo, DemoUsers.TRADER, "trader");

		assertThat(startupFailure(database, withoutDemo(ADMIN_USERNAME, ADMIN_PASSWORD, ADMIN_NAME, ADMIN_EMAIL,
				ADMIN_PHONE)))
			.isInstanceOf(IllegalStateException.class)
			.hasMessage(DEMO_DATABASE);

		// refused before anything was written: no admin, and nothing else
		assertThat(demo.queryForList("SELECT username FROM app_user", String.class)).containsExactly("trader");
	}

	@Test
	void aDemoAccountIsRefusedWhateverTheFirstAdminValues() {
		// this database has its admin, and the values of the first one: the demo account is refused before either counts
		insertDemoAccount(jdbc, DemoUsers.REQUESTER_2, "requester2");
		try {
			assertThatIllegalStateException().isThrownBy(() -> firstAdmin.run(new DefaultApplicationArguments()))
				.withMessage(DEMO_DATABASE);
			assertThatIllegalStateException()
				.isThrownBy(() -> new FirstAdmin(users, passwords, "", "", "", "", "")
					.run(new DefaultApplicationArguments()))
				.withMessage(DEMO_DATABASE);
		}
		finally {
			jdbc.update("DELETE FROM app_user WHERE id = ?", DemoUsers.REQUESTER_2);
		}

		// and when the account is not there, nothing is refused
		firstAdmin.run(new DefaultApplicationArguments());
	}

	@Test
	void aRealDatabaseIsRefusedWithTheDemoData() {
		// a database in real use: it has its people, and none of them is a demo account
		String database = newDatabase();
		JdbcTemplate real = migrated(database);
		real.update("""
				INSERT INTO app_user (id, username, display_name, email, phone_number, role, active)
				VALUES (?, 'first.admin', 'Ada Admin', 'ada@example.com', '+905550000100', 'ADMIN', TRUE)""",
				UUID.randomUUID());
		int systems = real.queryForObject("SELECT count(*) FROM connected_system", Integer.class);

		// DEMO_DATA is true unless it is said not to be, and a restart that forgot to say so would give this database
		// the demo accounts, with passwords and keys that are written in the README
		assertThat(startupFailure(database, "--app.demo.enabled=true")).isInstanceOf(IllegalStateException.class)
			.hasMessage(REAL_DATABASE);

		// nothing was seeded: not a demo user, and not a demo system
		assertThat(real.queryForObject("SELECT count(*) FROM app_user WHERE id IN (%s)"
			.formatted(String.join(", ", Collections.nCopies(DemoUsers.ALL.size(), "?"))), Integer.class,
				DemoUsers.ALL.toArray())).isZero();
		assertThat(real.queryForList("SELECT username FROM app_user", String.class)).containsExactly("first.admin");
		assertThat(real.queryForObject("SELECT count(*) FROM connected_system", Integer.class)).isEqualTo(systems);
	}

	@Test
	void aDatabaseWithUsersAndNoDemoAccountIsInRealUseAndOneWithDemoAccountsIsNot() {
		RealDatabaseGuard guard = new RealDatabaseGuard(users);

		// this database has its admin, and no demo account
		assertThatIllegalStateException().isThrownBy(() -> guard.run(new DefaultApplicationArguments()))
			.withMessage(REAL_DATABASE);

		// a demo database holds the demo accounts, and also the people an admin added to it: it starts
		insertDemoAccount(jdbc, DemoUsers.TRADER_2, "trader2");
		try {
			guard.run(new DefaultApplicationArguments());
		}
		finally {
			jdbc.update("DELETE FROM app_user WHERE id = ?", DemoUsers.TRADER_2);
		}

		assertThatIllegalStateException().isThrownBy(() -> guard.run(new DefaultApplicationArguments()))
			.withMessage(REAL_DATABASE);
	}

	// Without the demo data

	@Test
	void theConfigTellsThereIsNoDemo() {
		assertThat(mvc.get().uri("/api/config")).hasStatusOk().bodyJson().isStrictlyEqualTo("{\"demo\":false}");
	}

	@Test
	void theDemoCodeEndpointDoesNotExist() {
		String token = tokenOf(login(linkedApprover().username(), OWN_PASSWORD));

		// a person with a linked code, who the endpoint would answer with the demo data on
		assertThat(get(token, "/api/auth/code/demo")).hasStatus(HttpStatus.NOT_FOUND);
	}

	@Test
	void anApproverWhoHasNotLinkedIsNotEligible() {
		AppUser withoutPhone = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
				"+905550000002", 1), OWN_PASSWORD, false);
		AppUser withPhone = linkedApprover();

		RequestId request = approvals.submit(SubjectRef.of("real-mode", unique("request")), 1, UserId.random(),
				"A request");

		assertThat(approvals.eligibleApprovers(request)).contains(withPhone.id()).doesNotContain(withoutPhone.id());
		assertThat(approvals.pendingFor(withPhone.id())).extracting(view -> view.id()).contains(request.value());
		assertThat(approvals.pendingFor(withoutPhone.id())).isEmpty();
		// they log in, to link a phone, and not for anything else
		assertThat(login(withoutPhone.username(), OWN_PASSWORD)).bodyJson().extractingPath("$.setup").isEqualTo("CODE");
	}

	// Who is told what at a login

	@Test
	void aSetupTokenOpensOnlyTheSetupSteps() {
		AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
				"+905550000002", 2), ONE_TIME_PASSWORD, true);
		String setupToken = tokenOf(login(approver.username(), ONE_TIME_PASSWORD));

		// the endpoints that have no role to refuse it, as well as the ones that have
		assertThat(get(setupToken, "/api/live")).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(get(setupToken, "/api/orders/" + UUID.randomUUID())).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(get(setupToken, "/api/users")).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(get(setupToken, "/api/approvals/pending")).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(get(setupToken, "/api/nothing-is-here")).hasStatus(HttpStatus.FORBIDDEN);
		// the setup steps, and no others
		assertThat(get(setupToken, "/api/auth/me")).hasStatusOk()
			.bodyJson().extractingPath("$.username").isEqualTo(approver.username());
		assertThat(post(setupToken, "/api/auth/code/setup", null)).hasStatusOk();
		// what is public stays public
		assertThat(mvc.get().uri("/api/config")).hasStatusOk();

		// the same person with their roles, and the same orders endpoint, which does not refuse them
		String token = completeSetup(approver.username(), ONE_TIME_PASSWORD);
		assertThat(get(token, "/api/orders/" + UUID.randomUUID())).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(get(token, "/api/users")).hasStatusOk();
	}

	@Test
	void confirmingTheCodeNeverSkipsAPendingPasswordChange() {
		AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
				"+905550000002", 2), ONE_TIME_PASSWORD, true);
		MvcTestResult login = login(approver.username(), ONE_TIME_PASSWORD);
		assertThat(login).bodyJson().extractingPath("$.setup").isEqualTo("PASSWORD");
		String token = read(login, "$.accessToken");

		// the phone first, though the password comes first at a login
		String key = read(post(token, "/api/auth/code/setup", null), "$.key");
		MvcTestResult linked = post(token, "/api/auth/code/confirm", codeBody(codeFor(key)));

		// the phone is linked, and the password is still to choose
		assertThat(linked).hasStatusOk();
		assertThat(linked).bodyJson().extractingPath("$.setup").isEqualTo("PASSWORD");
		assertThat(codes.linked(approver.id())).isTrue();
		String stillSetup = read(linked, "$.accessToken");
		assertThat(get(stillSetup, "/api/users")).hasStatus(HttpStatus.FORBIDDEN);

		MvcTestResult chosen = post(stillSetup, "/api/auth/password", passwordChange(ONE_TIME_PASSWORD, OWN_PASSWORD));
		assertThat(chosen).hasStatusOk();
		assertThat(chosen).bodyJson().doesNotHavePath("$.setup");
		assertThat(get(read(chosen, "$.accessToken"), "/api/users")).hasStatusOk();
	}

	@Test
	void aTraderChoosesAPasswordAndNothingElse() {
		AppUser trader = saved(AppUser.trader(unique("trader"), "Trader", "trader@example.com", "+905550000001"),
				ONE_TIME_PASSWORD, true);
		MvcTestResult login = login(trader.username(), ONE_TIME_PASSWORD);
		assertThat(login).bodyJson().extractingPath("$.setup").isEqualTo("PASSWORD");
		assertThat(get(read(login, "$.accessToken"), "/api/orders")).hasStatus(HttpStatus.FORBIDDEN);

		MvcTestResult chosen = post(read(login, "$.accessToken"), "/api/auth/password",
				passwordChange(ONE_TIME_PASSWORD, OWN_PASSWORD));

		// no phone for a trader: the roles at once
		assertThat(chosen).hasStatusOk();
		assertThat(chosen).bodyJson().doesNotHavePath("$.setup");
		assertThat(get(read(chosen, "$.accessToken"), "/api/orders")).hasStatusOk();
		assertThat(codes.linked(trader.id())).isFalse();
	}

	@Test
	void aPersonWhoGivesNoCodesHasNoPhoneToLink() {
		for (AppUser person : List.of(
				saved(AppUser.trader(unique("trader"), "Trader", "trader@example.com", "+905550000001"),
						ONE_TIME_PASSWORD, true),
				saved(AppUser.requester(unique("requester"), "Requester", "requester@example.com", "+905550000021"),
						ONE_TIME_PASSWORD, true))) {
			String token = tokenOf(login(person.username(), ONE_TIME_PASSWORD));

			MvcTestResult setup = post(token, "/api/auth/code/setup", null);
			assertThat(setup).as("setup for %s", person.role()).hasStatus(HttpStatus.CONFLICT);
			assertThat(setup).bodyJson().extractingPath("$.detail").isEqualTo("Only approvers and admins link a phone.");
			assertThat(post(token, "/api/auth/code/confirm", codeBody("123456"))).hasStatus(HttpStatus.CONFLICT);
			assertThat(jdbc.queryForObject("SELECT count(*) FROM user_code WHERE user_id = ?", Integer.class,
					person.id().value())).isZero();
		}
	}

	@Test
	void aSetupTokenThatIsStaleDoesNotBecomeATokenWithRoles() {
		AppUser trader = saved(AppUser.trader(unique("trader"), "Trader", "trader@example.com", "+905550000001"),
				ONE_TIME_PASSWORD, true);
		String stale = tokenOf(login(trader.username(), ONE_TIME_PASSWORD));
		// the password is chosen, with a token of its own: the one from the login is out of date
		assertThat(post(stale, "/api/auth/password", passwordChange(ONE_TIME_PASSWORD, OWN_PASSWORD))).hasStatusOk();

		// it could still link a phone, and be answered with the token of someone with nothing left to do
		assertThat(post(stale, "/api/auth/code/setup", null)).hasStatus(HttpStatus.CONFLICT);
		MvcTestResult confirmation = post(stale, "/api/auth/code/confirm", codeBody("123456"));
		assertThat(confirmation).hasStatus(HttpStatus.CONFLICT);
		assertThat(confirmation).bodyText().doesNotContain("accessToken");
		assertThat(get(stale, "/api/orders")).hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void someoneWithNothingToDoHasTheirRolesAtOnce() {
		AppUser approver = linkedApprover();

		MvcTestResult login = login(approver.username(), OWN_PASSWORD);

		assertThat(login).hasStatusOk();
		assertThat(login).bodyJson().doesNotHavePath("$.setup");
		assertThat(get(read(login, "$.accessToken"), "/api/approvals/pending")).hasStatusOk();
	}

	// The password

	@Test
	void aPasswordChangeNeedsTheCurrentPasswordAndASuitableNewOne() {
		AppUser person = saved(AppUser.requester(unique("requester"), "Requester", "requester@example.com",
				"+905550000021"), ONE_TIME_PASSWORD, true);
		String token = tokenOf(login(person.username(), ONE_TIME_PASSWORD));

		// the current password is the person's own
		assertThat(post(token, "/api/auth/password", passwordChange("not-the-password", OWN_PASSWORD)))
			.hasStatus(HttpStatus.FORBIDDEN);
		// and the new one is another
		assertThat(post(token, "/api/auth/password", passwordChange(ONE_TIME_PASSWORD, ONE_TIME_PASSWORD)))
			.hasStatus(HttpStatus.BAD_REQUEST);
		// at least 10 characters, and never one that the login would refuse
		for (String unsuitable : List.of("123456789", "a-password\\u0000of-my-own", "          ", "")) {
			assertThat(post(token, "/api/auth/password", passwordChange(ONE_TIME_PASSWORD, unsuitable)))
				.as("new password %s", unsuitable).hasStatus(HttpStatus.BAD_REQUEST);
		}
		assertThat(post(token, "/api/auth/password", "{\"password\":\"" + OWN_PASSWORD + "\"}"))
			.hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(post(token, "/api/auth/password", null)).hasStatus(HttpStatus.BAD_REQUEST);

		// nothing was changed by any of them
		assertThat(login(person.username(), ONE_TIME_PASSWORD)).bodyJson().extractingPath("$.setup").isEqualTo("PASSWORD");
		assertThat(jdbc.queryForObject("SELECT credentials_changed_at FROM app_user WHERE username = ?",
				OffsetDateTime.class, person.username())).isNull();
	}

	@Test
	void aPasswordHasAtLeastTenCharactersAndAtMostSeventyTwoBytes() {
		AppUser person = saved(AppUser.requester(unique("requester"), "Requester", "requester@example.com",
				"+905550000021"), ONE_TIME_PASSWORD, true);
		String token = tokenOf(login(person.username(), ONE_TIME_PASSWORD));
		String current = ONE_TIME_PASSWORD;

		// 10 characters, the least; 72 plain letters, the most there is room for; and as many letters of two bytes, or
		// characters of three, as fill the same 72 bytes: 36 and 24
		for (String chosen : List.of("1234567890", "p".repeat(72), "ş".repeat(36), "€".repeat(24))) {
			MvcTestResult changed = post(token, "/api/auth/password", passwordChange(current, chosen));

			assertThat(changed).as("a password of %d bytes", chosen.getBytes(StandardCharsets.UTF_8).length)
				.hasStatusOk();
			assertThat(login(person.username(), chosen)).hasStatusOk();
			token = read(changed, "$.accessToken");
			current = chosen;
		}
	}

	@Test
	void aPasswordOfMoreThanSeventyTwoBytesIsRefusedInTheAppsOwnWords() {
		AppUser person = saved(AppUser.requester(unique("requester"), "Requester", "requester@example.com",
				"+905550000021"), ONE_TIME_PASSWORD, true);
		String token = tokenOf(login(person.username(), ONE_TIME_PASSWORD));

		// more characters than that, and so more bytes: refused as any other value that is not suitable is
		for (String tooLong : List.of("p".repeat(73), "p".repeat(129), "p".repeat(100_000))) {
			MvcTestResult refused = post(token, "/api/auth/password", passwordChange(ONE_TIME_PASSWORD, tooLong));

			assertThat(refused).as("a password of %d characters", tooLong.length()).hasStatus(HttpStatus.BAD_REQUEST);
			assertThat(refused).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
			assertThat(refused).bodyJson().extractingPath("$").asMap().containsOnlyKeys(PROBLEM_FIELDS);
			assertThat(refused).bodyText().doesNotContain("cannot be more than");
		}
		// 37 two-byte letters are 37 characters and 74 bytes, 25 characters of three bytes are 75, and 19 of four bytes
		// are 38 characters and 76: these say what is wrong, in the same shape, and nothing of the library that would
		// have refused them
		for (String tooManyBytes : List.of("ş".repeat(37), "€".repeat(25), "😀".repeat(19))) {
			MvcTestResult refused = post(token, "/api/auth/password", passwordChange(ONE_TIME_PASSWORD, tooManyBytes));

			assertThat(refused).as("a password of %d characters", tooManyBytes.length()).hasStatus(HttpStatus.BAD_REQUEST);
			assertThat(refused).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
			assertThat(refused).bodyJson().extractingPath("$").asMap().containsOnlyKeys(PROBLEM_FIELDS);
			assertThat(refused).bodyJson().extractingPath("$.detail").isEqualTo("The new password may take at most 72 "
					+ "bytes in UTF-8, and a character outside ASCII takes two to four.");
		}

		assertThat(login(person.username(), ONE_TIME_PASSWORD)).bodyJson().extractingPath("$.setup").isEqualTo("PASSWORD");
	}

	@Test
	void aPasswordOfMoreThanSeventyTwoBytesIsAWrongPassword() {
		String longest = "p".repeat(72);
		AppUser person = saved(AppUser.requester(unique("requester"), "Requester", "requester@example.com",
				"+905550000021"), longest, true);
		assertThat(login(person.username(), longest)).hasStatusOk();

		// BCrypt reads the first 72 bytes of a password and no more, which would let a longer one log in as this one:
		// nobody can choose a password that long, so any that is, is wrong, and is told so as any wrong password is
		for (String longer : List.of(longest + "x", longest + "p".repeat(1_000), "p".repeat(100_000))) {
			MvcTestResult refused = login(person.username(), longer);

			assertThat(refused).as("a password of %d characters", longer.length()).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(refused).bodyJson().extractingPath("$.detail").isEqualTo("Wrong username or password");
		}

		// and as the current password of a change, which the person has to give right
		String token = tokenOf(login(person.username(), longest));
		assertThat(post(token, "/api/auth/password", passwordChange(longest + "x", OWN_PASSWORD)))
			.hasStatus(HttpStatus.FORBIDDEN);
		assertThat(post(token, "/api/auth/password", passwordChange(longest, OWN_PASSWORD))).hasStatusOk();
	}

	@Test
	void choosingAPasswordMarksTheMomentAndEndsTheOneTimePassword() {
		AppUser person = saved(AppUser.requester(unique("requester"), "Requester", "requester@example.com",
				"+905550000021"), ONE_TIME_PASSWORD, true);
		String token = tokenOf(login(person.username(), ONE_TIME_PASSWORD));
		assertThat(changedAt(person)).isNull();

		Instant before = Instant.now();
		MvcTestResult chosen = post(token, "/api/auth/password", passwordChange(ONE_TIME_PASSWORD, OWN_PASSWORD));
		Instant after = Instant.now();

		assertThat(chosen).hasStatusOk();
		assertThat(jdbc.queryForObject("SELECT password_change_required FROM app_user WHERE username = ?", Boolean.class,
				person.username())).isFalse();
		assertThat(passwordHashOf(person.username())).startsWith("{bcrypt}$2");
		assertThat(login(person.username(), ONE_TIME_PASSWORD)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(login(person.username(), OWN_PASSWORD)).hasStatusOk();

		// the moment is there for the sessions that came before it; the token the change returns is not one of them:
		// it was issued in the same second or later, and tokens carry whole seconds
		Instant changedAt = changedAt(person);
		assertThat(changedAt).isBetween(before.minusSeconds(1), after.plusSeconds(1));
		Instant issuedAt = jwtDecoder.decode(read(chosen, "$.accessToken")).getIssuedAt();
		assertThat(issuedAt.getNano()).isZero();
		assertThat(issuedAt).isAfterOrEqualTo(changedAt.truncatedTo(ChronoUnit.SECONDS));
	}

	@Test
	void aPasswordChangeIsOnlyForSomeoneWhoCanStillLogIn() {
		AppUser person = saved(AppUser.requester(unique("requester"), "Requester", "requester@example.com",
				"+905550000021"), ONE_TIME_PASSWORD, true);
		String token = tokenOf(login(person.username(), ONE_TIME_PASSWORD));
		jdbc.update("UPDATE app_user SET active = FALSE WHERE username = ?", person.username());

		assertThat(post(token, "/api/auth/password", passwordChange(ONE_TIME_PASSWORD, OWN_PASSWORD)))
			.hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(post(token, "/api/auth/code/setup", null)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(post(token, "/api/auth/code/confirm", codeBody("123456"))).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(login(person.username(), ONE_TIME_PASSWORD)).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	// The phone

	@Test
	void aCodeIsRefusedUntilItIsRightAndFiveWrongOnesCloseCodeEntry() {
		AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
				"+905550000002", 2), OWN_PASSWORD, false);
		String token = tokenOf(login(approver.username(), OWN_PASSWORD));
		String key = read(post(token, "/api/auth/code/setup", null), "$.key");
		String wrong = wrongCodeFor(key);

		for (int attempt = 1; attempt <= 4; attempt++) {
			MvcTestResult refused = post(token, "/api/auth/code/confirm", codeBody(wrong));
			assertThat(refused).as("wrong code %d", attempt).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(refused).bodyJson().extractingPath("$.detail").isEqualTo("The one-time code was not accepted");
		}
		// what is not six digits is a wrong code too; the fifth in a row closes code entry, as it does for a decision
		assertThat(post(token, "/api/auth/code/confirm", codeBody("not a code"))).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
		// and it stays closed to the right code
		assertThat(post(token, "/api/auth/code/confirm", codeBody(codeFor(key)))).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
		assertThat(codes.linked(approver.id())).isFalse();
		assertThat(jdbc.queryForObject("SELECT locked_until > now() FROM user_code WHERE user_id = ?", Boolean.class,
				approver.id().value())).isTrue();

		// a blank code is no attempt at all
		assertThat(post(token, "/api/auth/code/confirm", codeBody(" "))).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(post(token, "/api/auth/code/confirm", "{}")).hasStatus(HttpStatus.BAD_REQUEST);
	}

	@Test
	void startingTheSetupOverOpensCodeEntryAgain() {
		AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
				"+905550000002", 2), OWN_PASSWORD, false);
		String token = tokenOf(login(approver.username(), OWN_PASSWORD));
		String first = read(post(token, "/api/auth/code/setup", null), "$.key");
		for (int attempt = 1; attempt <= 5; attempt++) {
			post(token, "/api/auth/code/confirm", codeBody(wrongCodeFor(first)));
		}
		assertThat(post(token, "/api/auth/code/confirm", codeBody(codeFor(first)))).hasStatus(HttpStatus.TOO_MANY_REQUESTS);

		// what was tried on the old secret says nothing of a new one: the person starts again instead of waiting
		String second = read(post(token, "/api/auth/code/setup", null), "$.key");
		assertThat(jdbc.queryForMap("SELECT failures, locked_until, last_step FROM user_code WHERE user_id = ?",
				approver.id().value())).containsEntry("failures", 0).containsEntry("locked_until", null)
					.containsEntry("last_step", null);
		assertThat(post(token, "/api/auth/code/confirm", codeBody(codeFor(second)))).hasStatusOk();
		assertThat(codes.linked(approver.id())).isTrue();
	}

	@Test
	void aCodeMayBeTypedWithSpacesAsAnAuthenticatorAppShowsIt() {
		AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
				"+905550000002", 2), OWN_PASSWORD, false);
		String token = tokenOf(login(approver.username(), OWN_PASSWORD));
		String code = codeFor(read(post(token, "/api/auth/code/setup", null), "$.key"));

		// three digits, a space, three digits, with a space on each side
		MvcTestResult confirmed = post(token, "/api/auth/code/confirm",
				codeBody(" " + code.substring(0, 3) + " " + code.substring(3) + " "));

		assertThat(confirmed).hasStatusOk();
		assertThat(codes.linked(approver.id())).isTrue();
	}

	@Test
	void aNewSetupReplacesOneThatWasNotConfirmed() {
		AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
				"+905550000002", 2), OWN_PASSWORD, false);
		String token = tokenOf(login(approver.username(), OWN_PASSWORD));
		String first = read(post(token, "/api/auth/code/setup", null), "$.key");
		String second = read(post(token, "/api/auth/code/setup", null), "$.key");
		assertThat(second).isNotEqualTo(first);
		// the phone that took the first key shows codes the server no longer expects (barring a one in a million)
		assumeThat(codesAround(second)).doesNotContain(codeFor(first));

		assertThat(post(token, "/api/auth/code/confirm", codeBody(codeFor(first)))).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(codes.linked(approver.id())).isFalse();
		assertThat(post(token, "/api/auth/code/confirm", codeBody(codeFor(second)))).hasStatusOk();
		assertThat(codes.linked(approver.id())).isTrue();
	}

	@Test
	void theKeyIsSealedAndLinkedOnlyByItsFirstRightCode() {
		AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
				"+905550000002", 2), OWN_PASSWORD, false);
		String token = tokenOf(login(approver.username(), OWN_PASSWORD));

		String key = read(post(token, "/api/auth/code/setup", null), "$.key");

		// kept sealed, and waiting: nothing is checked against it as a decision's code until it is linked
		String stored = jdbc.queryForObject("SELECT secret FROM user_code WHERE user_id = ?", String.class,
				approver.id().value());
		assertThat(stored).startsWith("v1:").doesNotContain(key.replace(" ", ""));
		assertThat(jdbc.queryForObject("SELECT linked_at IS NULL FROM user_code WHERE user_id = ?", Boolean.class,
				approver.id().value())).isTrue();
		assertThat(codes.verify(approver.id(), codeFor(key))).isEqualTo(CodeVerdict.REFUSED);

		assertThat(post(token, "/api/auth/code/confirm", codeBody(codeFor(key)))).hasStatusOk();

		assertThat(jdbc.queryForObject("SELECT linked_at IS NOT NULL FROM user_code WHERE user_id = ?", Boolean.class,
				approver.id().value())).isTrue();
		// the code that linked it is used: the next decision needs the next one
		assertThat(codes.verify(approver.id(), codeFor(key))).isEqualTo(CodeVerdict.REFUSED);
	}

	@Test
	void aLinkedPhoneCannotBeSetUpAgain() {
		AppUser approver = linkedApprover();
		String token = tokenOf(login(approver.username(), OWN_PASSWORD));
		String sealed = jdbc.queryForObject("SELECT secret FROM user_code WHERE user_id = ?", String.class,
				approver.id().value());

		MvcTestResult refused = post(token, "/api/auth/code/setup", null);

		assertThat(refused).hasStatus(HttpStatus.CONFLICT);
		// the phone they have is the phone they keep
		assertThat(jdbc.queryForObject("SELECT secret FROM user_code WHERE user_id = ?", String.class,
				approver.id().value())).isEqualTo(sealed);
		assertThat(codes.linked(approver.id())).isTrue();
	}

	@Test
	void aCodeIsRefusedWhereNoSetupWaitsForOne() {
		AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
				"+905550000002", 2), OWN_PASSWORD, false);
		String token = tokenOf(login(approver.username(), OWN_PASSWORD));

		// nothing was started
		assertThat(post(token, "/api/auth/code/confirm", codeBody("123456"))).hasStatus(HttpStatus.FORBIDDEN);

		// and for a phone that is linked, a code is not a confirmation of anything
		AppUser linked = linkedApprover();
		assertThat(post(tokenOf(login(linked.username(), OWN_PASSWORD)), "/api/auth/code/confirm", codeBody("123456")))
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void everyoneNeedsAToken() {
		assertThat(mvc.post().uri("/api/auth/password").contentType(MediaType.APPLICATION_JSON)
			.content(passwordChange(ONE_TIME_PASSWORD, OWN_PASSWORD))).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(mvc.post().uri("/api/auth/code/setup")).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(mvc.post().uri("/api/auth/code/confirm").contentType(MediaType.APPLICATION_JSON)
			.content(codeBody("123456"))).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	// What the tests do as a person does

	/**
	 * Takes a person through the steps of their first login, as the web app does, and returns the token they end with:
	 * the password they choose is {@link #OWN_PASSWORD}, and a code is worked out from the key of their setup the way
	 * their phone does. Whichever steps they have, in the order the answers tell, none for someone who has none.
	 */
	String completeSetup(String username, String oneTimePassword) {
		MvcTestResult step = login(username, oneTimePassword);
		assertThat(step).hasStatusOk();
		String token = read(step, "$.accessToken");
		for (String pending = setupOf(step); pending != null; pending = setupOf(step)) {
			step = switch (pending) {
				case "PASSWORD" -> post(token, "/api/auth/password", passwordChange(oneTimePassword, OWN_PASSWORD));
				case "CODE" -> {
					String key = read(post(token, "/api/auth/code/setup", null), "$.key");
					yield post(token, "/api/auth/code/confirm", codeBody(codeFor(key)));
				}
				default -> throw new AssertionError("A step the web app does not know: " + pending);
			};
			assertThat(step).as("the step %s", pending).hasStatusOk();
			token = read(step, "$.accessToken");
		}
		return token;
	}

	MvcTestResult login(String username, String password) {
		return mvc.post().uri("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}").exchange();
	}

	/** Answers within moments, also where the endpoint would stream until the token expires, as the live one does. */
	private MvcTestResult get(String token, String uri) {
		return mvc.get().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange(Duration.ofSeconds(3));
	}

	private MvcTestResult post(String token, String uri, String body) {
		var request = mvc.post().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		return (body == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(body)).exchange();
	}

	private static String passwordChange(String current, String password) {
		return "{\"current\":\"" + current + "\",\"password\":\"" + password + "\"}";
	}

	private static String codeBody(String code) {
		return "{\"code\":\"" + code + "\"}";
	}

	private String tokenOf(MvcTestResult login) {
		assertThat(login).hasStatusOk();
		return read(login, "$.accessToken");
	}

	/** The step a login or a setup step answered with, or null when the answer has none. */
	private static String setupOf(MvcTestResult answer) {
		try {
			return JsonPath.read(answer.getResponse().getContentAsString(), "$.setup");
		}
		catch (PathNotFoundException e) {
			return null;
		}
		catch (UnsupportedEncodingException e) {
			throw new IllegalStateException(e);
		}
	}

	/** The code a phone that took {@code key} shows now. */
	private static String codeFor(String key) {
		return Totp.code(Base32.decode(key), Totp.stepAt(Instant.now()));
	}

	/** The codes that count now, and a step further on both sides, for a phone that took {@code key}. */
	private static Set<String> codesAround(String key) {
		long step = Totp.stepAt(Instant.now());
		Set<String> around = new HashSet<>();
		for (long at = step - 2; at <= step + 2; at++) {
			around.add(Totp.code(Base32.decode(key), at));
		}
		return around;
	}

	/** A code that is wrong now, whatever step the server counts in: it is none of the codes around this one. */
	private static String wrongCodeFor(String key) {
		Set<String> around = codesAround(key);
		return IntStream.iterate(0, n -> n + 1)
			.mapToObj(n -> String.format(Locale.ROOT, "%06d", n))
			.filter(code -> !around.contains(code))
			.findFirst()
			.orElseThrow();
	}

	// The people

	private AppUser saved(AppUser person, String password, boolean passwordToChoose) {
		person.changePassword(passwords.encode(password));
		if (passwordToChoose) {
			person.requirePasswordChange();
		}
		return users.save(person);
	}

	/** An approver with a phone linked and a password of their own, who has nothing to set up. */
	private AppUser linkedApprover() {
		AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
				"+905550000002", 1), OWN_PASSWORD, false);
		codes.linkNow(approver.id());
		return approver;
	}

	private UserId userIdOf(String username) {
		return new UserId(jdbc.queryForObject("SELECT id FROM app_user WHERE username = ?", UUID.class, username));
	}

	private String passwordHashOf(String username) {
		return jdbc.queryForObject("SELECT password_hash FROM app_user WHERE username = ?", String.class, username);
	}

	private Instant changedAt(AppUser person) {
		OffsetDateTime changedAt = jdbc.queryForObject("SELECT credentials_changed_at FROM app_user WHERE username = ?",
				OffsetDateTime.class, person.username());
		return changedAt == null ? null : changedAt.toInstant();
	}

	private static String unique(String prefix) {
		return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
	}

	/**
	 * What stopped the application from starting on {@code database} with these settings, each as {@code --name=value};
	 * a start that is not stopped fails the test. Spring Boot logs a failed start with its whole stack, and the failure
	 * is what is wanted here, so the application is told to leave that out of the log: through its own settings, as a
	 * level set beforehand is lost when it starts the logging system again.
	 */
	private static Throwable startupFailure(String database, String... settings) {
		List<String> arguments = new ArrayList<>(List.of("--server.port=0", "--spring.datasource.url=" + urlOf(database),
				"--spring.datasource.username=" + POSTGRES.getUsername(),
				"--spring.datasource.password=" + POSTGRES.getPassword(),
				"--spring.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers(),
				"--app.security.jwt-secret=" + JWT_SECRET, "--app.security.encryption-key=" + ENCRYPTION_KEY,
				"--logging.level." + SpringApplication.class.getName() + "=OFF"));
		arguments.addAll(List.of(settings));
		try (ConfigurableApplicationContext started = new SpringApplicationBuilder(ApprovalSystemApplication.class)
			.run(arguments.toArray(String[]::new))) {
			throw new AssertionError("The application started on " + database + " though it should have been stopped");
		}
		catch (RuntimeException failure) {
			return failure;
		}
		finally {
			// the level belongs to the logging system, which outlives the application that was stopped
			LoggingSystem.get(RealModeTests.class.getClassLoader()).setLogLevel(SpringApplication.class.getName(), null);
		}
	}

	/** The settings of a start without the demo data, with these values for the first admin. They are given on the
	 * command line, which beats whatever the environment of the machine holds. */
	private static String[] withoutDemo(String username, String password, String name, String email, String phone) {
		return new String[] { "--app.demo.enabled=false", "--app.first-admin.username=" + username,
				"--app.first-admin.password=" + password, "--app.first-admin.name=" + name,
				"--app.first-admin.email=" + email, "--app.first-admin.phone=" + phone };
	}

	/** A database of its own, migrated, with the schema of the application and nothing in it. */
	private static JdbcTemplate migrated(String database) {
		Flyway.configure().dataSource(urlOf(database), POSTGRES.getUsername(), POSTGRES.getPassword()).load().migrate();
		return new JdbcTemplate(new DriverManagerDataSource(urlOf(database), POSTGRES.getUsername(),
				POSTGRES.getPassword()));
	}

	/** An account of the demo data, as the demo seeder makes it. */
	private static void insertDemoAccount(JdbcTemplate database, UUID id, String username) {
		database.update("""
				INSERT INTO app_user (id, username, display_name, email, phone_number, role, active)
				VALUES (?, ?, 'Demo Person', 'demo@example.com', '+905550000001', 'REQUESTER', TRUE)""", id, username);
	}

	// The database

	/** Makes an empty database on the shared PostgreSQL, and returns its name. */
	private static String newDatabase() {
		String name = "realmode_" + UUID.randomUUID().toString().replace("-", "");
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
}

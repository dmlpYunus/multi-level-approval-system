package io.github.dmlpyunus.approvalsystem.identity;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static io.github.dmlpyunus.approvalsystem.LockWaits.awaitAWaiterBehindThisTransaction;
import static io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration.KAFKA;
import static io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration.POSTGRES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;

import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.PathNotFoundException;
import io.github.dmlpyunus.approvalsystem.ApprovalSystemApplication;
import io.github.dmlpyunus.approvalsystem.DemoCodes;
import io.github.dmlpyunus.approvalsystem.TestTokens;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.CodeVerdict;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.audit.AuditTrail;
import io.github.dmlpyunus.approvalsystem.secrets.SecretCipher;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

/**
 * Real use, without the demo data: the first admin comes from the environment, and people choose a password of their
 * own and link their phone at their first login. Runs against a database of its own, empty and migrated, because the
 * other tests share one that holds the demo people.
 * <p>
 * The first admin is the first admin of the database: only
 * {@link Startup#theFirstAdminComesFromTheEnvironment} logs in as them. Everyone else in these tests is saved through
 * the repository, as an admin's new user will be, and with a one-time password when they have steps to take. The admin
 * who manages users in these tests is one of those, and is removed with the test, so that the first admin is the only
 * admin there is for the tests that count them.
 * <p>
 * The sample requests of the demo systems are on, as they are outside the tests: without the demo data nothing is sent
 * all the same.
 */
@SpringBootTest(properties = { "app.demo.enabled=false", "app.demo.sample-requests.enabled=true",
		"app.security.jwt-secret=" + RealModeTests.JWT_SECRET,
		"app.security.encryption-key=" + RealModeTests.ENCRYPTION_KEY,
		"app.first-admin.username=" + RealModeTests.ADMIN_USERNAME,
		"app.first-admin.password=" + RealModeTests.ADMIN_PASSWORD, "app.first-admin.name=" + RealModeTests.ADMIN_NAME,
		"app.first-admin.email=" + RealModeTests.ADMIN_EMAIL, "app.first-admin.phone=" + RealModeTests.ADMIN_PHONE })
@AutoConfigureMockMvc
@Import({ RealModeTests.Clocks.class, RealModeTests.EndedTokens.class })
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

	/** The 16 characters of a one-time password an admin hands over, in four groups of four. */
	static final String ONE_TIME_PASSWORD_FORMAT = "[abcdefghjkmnpqrstuvwxyz23456789]{4}"
			+ "(-[abcdefghjkmnpqrstuvwxyz23456789]{4}){3}";

	/** The fields of a problem, which every refusal of a value is made of. */
	static final String[] PROBLEM_FIELDS = { "detail", "status", "title" };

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
	@Autowired JwtEncoder jwtEncoder;
	@Autowired FirstAdmin firstAdmin;
	@Autowired AuditTrail auditTrail;
	@Autowired UserAdministration administration;
	@Autowired AccountSetup setup;
	@Autowired UserCodeRepository userCodes;
	@Autowired TransactionTemplate transactions;
	@Autowired PlatformTransactionManager transactionManager;
	@Autowired SteerableClock clock;
	@Autowired EndedTokens ended;
	@Autowired SecretCipher cipher;

	/** The admins that a test made to manage users with, who are removed when it ends. */
	final List<UUID> admins = new ArrayList<>();

	@AfterEach
	void letTheClockRun() {
		clock.letGo();
	}

	@AfterEach
	void removeTheAdmins() {
		for (UUID admin : admins) {
			jdbc.update("DELETE FROM user_code WHERE user_id = ?", admin);
			jdbc.update("DELETE FROM app_user WHERE id = ?", admin);
		}
	}

	/**
	 * The first admin comes from the environment at startup, a database that does not match the demo setting is
	 * refused, and without the demo data there are no demo people and an approver who has not linked is not eligible.
	 */
	@Nested
	class Startup {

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
					SELECT display_name, email, phone_number, role, active, password_change_required, password_hash,
						one_time_password_expires_at
					FROM app_user WHERE username = ?""", ADMIN_USERNAME))
				.containsEntry("display_name", ADMIN_NAME)
				.containsEntry("email", ADMIN_EMAIL)
				.containsEntry("phone_number", ADMIN_PHONE)
				.containsEntry("role", "ADMIN")
				.containsEntry("active", true)
				.containsEntry("password_change_required", true)
				// the operator chose this password: it has no end
				.containsEntry("one_time_password_expires_at", null)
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
			FirstAdmin withoutValues = new FirstAdmin(users, passwords, null, null, "", "", "", "", "");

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
					.isThrownBy(() -> new FirstAdmin(users, passwords, null, null, "", "", "", "", "")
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
		void theDemoPeopleAreNotListed() {
			assertThat(mvc.get().uri("/api/demo/users")).hasStatus(HttpStatus.NOT_FOUND);
		}

		@Test
		void theDemoSystemsSendNoSamplesAndTheAdminHasNoButtonForOne() {
			String admin = tokenOf(login(linkedAdmin().username(), OWN_PASSWORD));

			assertThat(post(admin, "/api/admin/sample-requests", null)).hasStatus(HttpStatus.NOT_FOUND);
			// none at startup, and none at the admin's login
			assertThat(jdbc.queryForObject(
					"SELECT count(*) FROM approval_request WHERE subject_type IN ('announcement', 'price-change')",
					Integer.class)).isZero();
		}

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
	}

	/** What each person is told at a login, and the choosing of a password of their own. */
	@Nested
	class PasswordAndSetup {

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
				assertThat(setup).bodyJson().extractingPath("$.reason").isEqualTo("CODE_NOT_FOR_ROLE");
				assertThat(post(token, "/api/auth/code/confirm", codeBody("123456"))).hasStatus(HttpStatus.CONFLICT);
				assertThat(jdbc.queryForObject("SELECT count(*) FROM user_code WHERE user_id = ?", Integer.class,
						person.id().value())).isZero();
			}
		}

		@Test
		void aSetupTokenThatIsStaleDoesNotBecomeATokenWithRoles() {
			AppUser trader = saved(AppUser.trader(unique("trader"), "Trader", "trader@example.com", "+905550000001"),
					ONE_TIME_PASSWORD, true);
			String loginToken = tokenOf(login(trader.username(), ONE_TIME_PASSWORD));
			// the password is chosen, with a token of its own: the one from the login is out of date
			assertThat(post(loginToken, "/api/auth/password", passwordChange(ONE_TIME_PASSWORD, OWN_PASSWORD))).hasStatusOk();
			// A token issued before the change is refused outright, see
			// aSetupTokenIssuedBeforeThePasswordWasChosenIsRefused. A setup token that carries the stamp of the credentials
			// they have now is not, and it is as stale, since it names a step they have taken: the steps themselves must
			// not open anything to it either.
			String stale = setupTokenOf(trader);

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
			MvcTestResult wrong = post(token, "/api/auth/password", passwordChange(longest + "x", OWN_PASSWORD));
			assertThat(wrong).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(wrong).bodyJson().extractingPath("$.reason").isEqualTo("WRONG_PASSWORD");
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

			// the moment is the stamp of their credentials from now on, and the token the change returns carries it: the
			// sessions that came before it have another stamp, or none. Tokens still carry their issue time in whole
			// seconds
			Instant changedAt = changedAt(person);
			assertThat(changedAt).isBetween(before.minusSeconds(1), after.plusSeconds(1));
			Jwt returned = jwtDecoder.decode(read(chosen, "$.accessToken"));
			assertThat(returned.getClaimAsString("stamp")).isEqualTo(changedAt.toString());
			assertThat(returned.getIssuedAt().getNano()).isZero();
			assertThat(jwtDecoder.decode(token).getClaimAsString("stamp")).isNull();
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
	}

	/** The account events that are written to the audit trail, and the refused ones that are not. */
	@Nested
	class AuditEntries {

		@Test
		void theFirstAdminsCreationIsAnEntryWithNoActor() {
			UUID admin = userIdOf(ADMIN_USERNAME).value();

			// found by its action: what the first admin does later (a password, a phone) is about them too
			assertThat(entriesAbout(admin).stream().filter(entry -> "ADMIN_CREATED".equals(entry.get("action"))))
				.hasSize(1).first().satisfies(entry -> assertThat(entry).containsEntry("actor_id", null)
					.containsEntry("subject_type", "user").containsEntry("title", ADMIN_NAME));
			assertThat(auditTrail.check().intact()).isTrue();
		}

		@Test
		void aPasswordOfTheirOwnIsAnEntryWithTheUserAsActor() {
			AppUser person = saved(AppUser.trader(unique("trader"), "Trader", "trader@example.com", "+905550000001"),
					ONE_TIME_PASSWORD, true);
			String token = tokenOf(login(person.username(), ONE_TIME_PASSWORD));

			assertThat(post(token, "/api/auth/password", passwordChange(ONE_TIME_PASSWORD, OWN_PASSWORD))).hasStatusOk();

			assertThat(entriesAbout(person.id().value())).first().satisfies(entry -> {
				assertThat(entry).containsEntry("action", "PASSWORD_CHANGED")
					.containsEntry("actor_id", person.id().value()).containsEntry("title", "Trader");
				assertThat(entry.toString()).doesNotContain(ONE_TIME_PASSWORD, OWN_PASSWORD);
			});
			assertThat(auditTrail.check().intact()).isTrue();
		}

		@Test
		void aPasswordChoiceThatIsRefusedWritesNoEntry() {
			AppUser person = saved(AppUser.trader(unique("trader"), "Trader", "trader@example.com", "+905550000001"),
					ONE_TIME_PASSWORD, true);
			String token = tokenOf(login(person.username(), ONE_TIME_PASSWORD));

			assertThat(post(token, "/api/auth/password", passwordChange("not-the-password", OWN_PASSWORD)))
				.hasStatus(HttpStatus.FORBIDDEN);
			assertThat(post(token, "/api/auth/password", passwordChange(ONE_TIME_PASSWORD, ONE_TIME_PASSWORD)))
				.hasStatus(HttpStatus.BAD_REQUEST);

			assertThat(entriesAbout(person.id().value())).isEmpty();
			assertThat(auditTrail.check().intact()).isTrue();
		}

		@Test
		void aLinkedPhoneIsAnEntryWithTheUserAsActor() {
			AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
					"+905550000002", 2), OWN_PASSWORD, false);
			String token = tokenOf(login(approver.username(), OWN_PASSWORD));
			String key = read(post(token, "/api/auth/code/setup", null), "$.key");

			// a wrong code links nothing and writes nothing
			assertThat(post(token, "/api/auth/code/confirm", codeBody(wrongCodeFor(key)))).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(entriesAbout(approver.id().value())).isEmpty();

			assertThat(post(token, "/api/auth/code/confirm", codeBody(codeFor(key)))).hasStatusOk();

			assertThat(entriesAbout(approver.id().value())).hasSize(1).first().satisfies(entry -> assertThat(entry)
				.containsEntry("action", "CODE_LINKED").containsEntry("actor_id", approver.id().value())
				.containsEntry("title", "Approver"));
			assertThat(auditTrail.check().intact()).isTrue();
		}

		@Test
		void theWrongCodeThatClosesCodeEntryIsOneEntryAndTheRefusedOnesWhileClosedAreNone() {
			AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
					"+905550000002", 2), OWN_PASSWORD, false);
			String token = tokenOf(login(approver.username(), OWN_PASSWORD));
			String key = read(post(token, "/api/auth/code/setup", null), "$.key");

			for (int attempt = 1; attempt <= 4; attempt++) {
				assertThat(post(token, "/api/auth/code/confirm", codeBody(wrongCodeFor(key)))).hasStatus(HttpStatus.FORBIDDEN);
			}
			assertThat(entriesAbout(approver.id().value())).isEmpty();

			assertThat(post(token, "/api/auth/code/confirm", codeBody(wrongCodeFor(key))))
				.hasStatus(HttpStatus.TOO_MANY_REQUESTS);
			assertThat(entriesAbout(approver.id().value())).hasSize(1).first().satisfies(entry -> assertThat(entry)
				.containsEntry("action", "CODE_LOCKED").containsEntry("actor_id", approver.id().value())
				.containsEntry("title", "Approver"));

			// closed: the right code and the wrong ones are refused, and none is an entry
			assertThat(post(token, "/api/auth/code/confirm", codeBody(codeFor(key)))).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
			assertThat(post(token, "/api/auth/code/confirm", codeBody(wrongCodeFor(key))))
				.hasStatus(HttpStatus.TOO_MANY_REQUESTS);
			assertThat(entriesAbout(approver.id().value())).hasSize(1);
			assertThat(auditTrail.check().intact()).isTrue();
		}

		@Test
		void fiveWrongCodesGivenWithADecisionCloseCodeEntryAsOneEntryToo() {
			UserId person = linkedApprover().id();

			for (int attempt = 1; attempt <= 4; attempt++) {
				assertThat(codes.verify(person, "000000")).isEqualTo(CodeVerdict.REFUSED);
			}
			assertThat(entriesAbout(person.value())).isEmpty();
			assertThat(codes.verify(person, "000000")).isEqualTo(CodeVerdict.LOCKED);
			assertThat(codes.verify(person, "000000")).isEqualTo(CodeVerdict.LOCKED);

			assertThat(entriesAbout(person.value())).hasSize(1).first().satisfies(entry -> assertThat(entry)
				.containsEntry("action", "CODE_LOCKED").containsEntry("actor_id", person.value()));
		}

		/** The entries of the trail about one user, the latest first, straight from the table. */
		private List<Map<String, Object>> entriesAbout(UUID user) {
			return jdbc.queryForList("""
					SELECT action, actor_id, subject_type, title FROM audit_entry
					WHERE subject_type = 'user' AND subject_id = ? ORDER BY seq DESC""", user.toString());
		}
	}

	/** Linking a phone with a one-time code, and the codes that are accepted, refused or told as used. */
	@Nested
	class PhoneAndCodes {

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
				assertThat(refused).bodyJson().extractingPath("$.reason").isEqualTo("CODE_REFUSED");
			}
			// what is not six digits is a wrong code too; the fifth in a row closes code entry, as it does for a decision
			MvcTestResult closedNow = post(token, "/api/auth/code/confirm", codeBody("not a code"));
			assertThat(closedNow).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
			assertThat(closedNow).bodyJson().extractingPath("$.reason").isEqualTo("CODE_LOCKED");
			Instant lockedUntil = jdbc.queryForObject("SELECT locked_until FROM user_code WHERE user_id = ?",
					OffsetDateTime.class, approver.id().value()).toInstant();
			assertThat(closedNow).bodyJson().extractingPath("$.lockedUntil").asString()
				.satisfies(until -> assertThat(Instant.parse(until)).isEqualTo(lockedUntil));
			// and it stays closed to the right code, which is told the same moment
			MvcTestResult stillClosed = post(token, "/api/auth/code/confirm", codeBody(codeFor(key)));
			assertThat(stillClosed).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
			assertThat(stillClosed).bodyJson().extractingPath("$.lockedUntil").asString()
				.satisfies(until -> assertThat(Instant.parse(until)).isEqualTo(lockedUntil));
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
		void aCodeOfMoreThanThirtyTwoCharactersIsNoAttempt() {
			AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
					"+905550000002", 2), OWN_PASSWORD, false);
			String token = tokenOf(login(approver.username(), OWN_PASSWORD));
			String key = read(post(token, "/api/auth/code/setup", null), "$.key");

			// the right code behind more whitespace than a code is given in: refused before it is read, and not counted
			assertThat(post(token, "/api/auth/code/confirm", codeBody(" ".repeat(27) + codeFor(key))))
				.hasStatus(HttpStatus.BAD_REQUEST);
			assertThat(codes.linked(approver.id())).isFalse();
			assertThat(jdbc.queryForObject("SELECT failures FROM user_code WHERE user_id = ?", Integer.class,
					approver.id().value())).isZero();

			assertThat(post(token, "/api/auth/code/confirm", codeBody(" ".repeat(26) + codeFor(key)))).hasStatusOk();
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
			assertThat(codes.verify(approver.id(), codeFor(key))).isEqualTo(CodeVerdict.USED);
		}

		/**
		 * An approver links the phone and approves at once, at a level that asks for a code: the app still shows the code
		 * that linked the phone, which is used. The answer says so, as nobody was guessing, and the next code decides.
		 */
		@Test
		void theCodeThatLinkedThePhoneIsToldAsUsedAndTheNextOneDecides() {
			AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
					"+905550000002", 5), OWN_PASSWORD, false);
			String setupToken = tokenOf(login(approver.username(), OWN_PASSWORD));
			String key = read(post(setupToken, "/api/auth/code/setup", null), "$.key");
			long linkedAt = Totp.stepAt(Instant.now());
			String linking = Totp.code(Base32.decode(key), linkedAt);
			String token = tokenOf(post(setupToken, "/api/auth/code/confirm", codeBody(linking)));
			// level 4 asks its approvers for a code
			RequestId request = approvals.submit(SubjectRef.of("real-mode", unique("request")), 4, UserId.random(),
					"A request");
			String approve = "/api/approvals/" + request.value() + "/approve";

			MvcTestResult used = post(token, approve, codeBody(linking));

			assertThat(used).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(used).bodyJson().extractingPath("$.violation").isEqualTo("CODE_USED");
			assertThat(jdbc.queryForObject("SELECT failures FROM user_code WHERE user_id = ?", Integer.class,
					approver.id().value())).isZero();
			// the code of the next step, which the tolerance lets in early
			assertThat(post(token, approve, codeBody(Totp.code(Base32.decode(key), linkedAt + 1))))
				.hasStatus(HttpStatus.NO_CONTENT);
		}

		/**
		 * A setup tells a code of a step that was used as a decision does. No step of the app leaves a setup that waits with
		 * a step used, as the code that is accepted links the phone at once: the test writes one, so that the answer to it is
		 * pinned all the same.
		 */
		@Test
		void aSetupTellsAUsedCodeAsUsed() {
			AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
					"+905550000002", 2), OWN_PASSWORD, false);
			String token = tokenOf(login(approver.username(), OWN_PASSWORD));
			String key = read(post(token, "/api/auth/code/setup", null), "$.key");
			jdbc.update("UPDATE user_code SET last_step = ? WHERE user_id = ?", Totp.stepAt(Instant.now()) + 1,
					approver.id().value());

			MvcTestResult used = post(token, "/api/auth/code/confirm", codeBody(codeFor(key)));

			assertThat(used).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(used).bodyJson().extractingPath("$.reason").isEqualTo("CODE_USED");
			assertThat(used).bodyJson().extractingPath("$.detail")
				.isEqualTo("The one-time code was used already: the next one is needed");
			assertThat(codes.linked(approver.id())).isFalse();
			assertThat(jdbc.queryForObject("SELECT failures FROM user_code WHERE user_id = ?", Integer.class,
					approver.id().value())).isZero();
		}

		@Test
		void aLinkedPhoneCannotBeSetUpAgain() {
			AppUser approver = linkedApprover();
			String token = tokenOf(login(approver.username(), OWN_PASSWORD));
			String sealed = jdbc.queryForObject("SELECT secret FROM user_code WHERE user_id = ?", String.class,
					approver.id().value());

			MvcTestResult refused = post(token, "/api/auth/code/setup", null);

			assertThat(refused).hasStatus(HttpStatus.CONFLICT);
			assertThat(refused).bodyJson().extractingPath("$.reason").isEqualTo("CODE_LINKED");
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
	}

	/** What an admin does with users: adding, resetting and closing them. */
	@Nested
	class UserManagement {

		@Test
		void aUserAddedInRealUseGetsAOneTimePassword() {
			String admin = tokenOf(login(linkedAdmin().username(), OWN_PASSWORD));
			String username = unique("added");

			MvcTestResult added = postWithCode(admin, "/api/admin/users", newUser(username, "APPROVER", 2));

			assertThat(added).hasStatus(HttpStatus.CREATED);
			// a password is not kept by a browser or a proxy
			assertThat(added.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
			// 16 characters in four groups, that the admin hands over; the person has a password to choose and no phone
			String oneTimePassword = read(added, "$.oneTimePassword");
			assertThat(oneTimePassword).matches(ONE_TIME_PASSWORD_FORMAT);
			assertThat(added).bodyJson().extractingPath("$.user.username").isEqualTo(username);
			assertThat(added).bodyJson().extractingPath("$.user.active").isEqualTo(true);
			assertThat(added).bodyJson().extractingPath("$.user.ready").isEqualTo(false);
			String id = read(added, "$.user.id");
			assertThat(passwordHashOf(username)).startsWith("{bcrypt}$2").doesNotContain(oneTimePassword);
			assertThat(jdbc.queryForObject("SELECT password_change_required FROM app_user WHERE username = ?", Boolean.class,
					username)).isTrue();
			assertThat(codes.linked(new UserId(UUID.fromString(id)))).isFalse();

			// shown once: the list of users and the trail, which an admin reads, never carry it
			assertThat(get(admin, "/api/admin/users")).hasStatusOk().bodyText().doesNotContain(oneTimePassword);
			assertThat(get(admin, "/api/audit?limit=20")).hasStatusOk().bodyText().doesNotContain(oneTimePassword);
			assertThat(get(admin, "/api/admin/users")).bodyJson()
				.extractingPath("$[?(@.id == '" + id + "')].ready").asArray().containsExactly(false);

			// their first login: a password of their own comes first, and the token opens no screen of an admin
			MvcTestResult login = login(username, oneTimePassword);
			assertThat(login).hasStatusOk();
			assertThat(login).bodyJson().extractingPath("$.setup").isEqualTo("PASSWORD");
			assertThat(get(read(login, "$.accessToken"), "/api/admin/users")).hasStatus(HttpStatus.FORBIDDEN);
			// an approver is not eligible before they link a phone
			RequestId request = approvals.submit(SubjectRef.of("real-mode", unique("request")), 1, UserId.random(),
					"A request");
			assertThat(approvals.eligibleApprovers(request)).doesNotContain(new UserId(UUID.fromString(id)));

			// the steps: the password, then the phone, and then they are ready
			String token = completeSetup(username, oneTimePassword);
			assertThat(get(token, "/api/approvals/pending")).hasStatusOk();
			assertThat(get(admin, "/api/admin/users")).bodyJson()
				.extractingPath("$[?(@.id == '" + id + "')].ready").asArray().containsExactly(true);
			assertThat(approvals.eligibleApprovers(approvals.submit(SubjectRef.of("real-mode", unique("request")), 1,
					UserId.random(), "Another request"))).contains(new UserId(UUID.fromString(id)));
			assertThat(login(username, oneTimePassword)).hasStatus(HttpStatus.UNAUTHORIZED);

			// the trail has the user, and not a password
			assertThat(trailText(admin, id)).contains("USER_ADDED", username).doesNotContain(oneTimePassword, OWN_PASSWORD);
		}

		@Test
		void aTraderAddedInRealUseHasOnlyAPasswordToChoose() {
			String admin = tokenOf(login(linkedAdmin().username(), OWN_PASSWORD));
			String username = unique("added");
			MvcTestResult added = post(admin, "/api/admin/users", newUser(username, "TRADER", null));
			assertThat(added).hasStatus(HttpStatus.CREATED);
			String oneTimePassword = read(added, "$.oneTimePassword");

			// no phone for a trader: ready when the password is chosen
			assertThat(added).bodyJson().extractingPath("$.user.ready").isEqualTo(false);
			completeSetup(username, oneTimePassword);

			assertThat(get(admin, "/api/admin/users")).bodyJson()
				.extractingPath("$[?(@.id == '" + read(added, "$.user.id") + "')].ready").asArray().containsExactly(true);
		}

		/**
		 * Nobody is the demo's own without the demo data, not even an account that carries the id of one: it is a person like
		 * any other, and the screen offers what it offers for everyone. UserAdministrationTests has the other side.
		 */
		@Test
		void withoutTheDemoDataNobodyIsTheDemosOwn() {
			String admin = tokenOf(login(linkedAdmin().username(), OWN_PASSWORD));
			MvcTestResult added = post(admin, "/api/admin/users", newUser(unique("added"), "TRADER", null));
			insertDemoAccount(jdbc, DemoUsers.REQUESTER_2, "requester2");
			try {
				MvcTestResult list = get(admin, "/api/admin/users");

				assertThat(list).hasStatusOk();
				assertThat(list).bodyJson().extractingPath("$[?(@.id == '" + DemoUsers.REQUESTER_2 + "')].demo").asArray()
					.containsExactly(false);
				assertThat(list).bodyJson().extractingPath("$[?(@.demo == true)]").asArray().isEmpty();
				assertThat(added).bodyJson().extractingPath("$.user.demo").isEqualTo(false);
			}
			finally {
				jdbc.update("DELETE FROM app_user WHERE id = ?", DemoUsers.REQUESTER_2);
			}
		}

		@Test
		void aResetPasswordEndsTheSessions() {
			String admin = tokenOf(login(linkedAdmin().username(), OWN_PASSWORD));
			String username = unique("reset");
			MvcTestResult added = postWithCode(admin, "/api/admin/users", newUser(username, "APPROVER", 2));
			String id = read(added, "$.user.id");
			String session = completeSetup(username, read(added, "$.oneTimePassword"));
			assertThat(get(session, "/api/approvals/pending")).hasStatusOk();

			MvcTestResult reset = postWithCode(admin, "/api/admin/users/" + id + "/reset-password", null);

			assertThat(reset).hasStatusOk();
			assertThat(reset.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
			String fresh = read(reset, "$.oneTimePassword");
			assertThat(fresh).matches(ONE_TIME_PASSWORD_FORMAT);
			assertThat(reset).bodyJson().extractingPath("$").asMap().containsOnlyKeys("oneTimePassword");
			// their session ends at the next call, and the password they chose does not log in any more
			assertThat(get(session, "/api/approvals/pending")).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(get(session, "/api/auth/me")).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(login(username, OWN_PASSWORD)).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(jdbc.queryForObject("SELECT password_change_required FROM app_user WHERE username = ?", Boolean.class,
					username)).isTrue();
			// the new one-time password logs in at once, to a password of their own to choose; the phone they linked stays
			// linked
			MvcTestResult login = login(username, fresh);
			assertThat(login).hasStatusOk();
			assertThat(login).bodyJson().extractingPath("$.setup").isEqualTo("PASSWORD");
			assertThat(get(read(login, "$.accessToken"), "/api/auth/me")).hasStatusOk();
			assertThat(codes.linked(new UserId(UUID.fromString(id)))).isTrue();
			assertThat(get(completeSetup(username, fresh), "/api/approvals/pending")).hasStatusOk();

			// each reset makes a one-time password of its own
			assertThat(read(postWithCode(admin, "/api/admin/users/" + id + "/reset-password", null), "$.oneTimePassword"))
				.matches(ONE_TIME_PASSWORD_FORMAT).isNotEqualTo(fresh);

			// the trail says who did it, and not what the password is
			String trail = trailText(admin, id);
			assertThat(trail).contains("PASSWORD_RESET", username).doesNotContain(fresh, OWN_PASSWORD);
			assertThat(trailEntries(admin, id)).first().satisfies(entry -> assertThat(entry)
				.containsEntry("action", "PASSWORD_RESET").containsEntry("changes", List.of())
				.containsEntry("title", "Added " + username));
		}

		@Test
		void aResetCodeMakesTheApproverIneligibleUntilLinked() {
			String admin = tokenOf(login(linkedAdmin().username(), OWN_PASSWORD));
			String username = unique("reset");
			MvcTestResult added = postWithCode(admin, "/api/admin/users", newUser(username, "APPROVER", 1));
			String id = read(added, "$.user.id");
			UserId person = new UserId(UUID.fromString(id));
			String session = completeSetup(username, read(added, "$.oneTimePassword"));
			RequestId earlier = approvals.submit(SubjectRef.of("real-mode", unique("request")), 1, UserId.random(),
					"A request before the reset");
			assertThat(approvals.eligibleApprovers(earlier)).contains(person);

			MvcTestResult reset = postWithCode(admin, "/api/admin/users/" + id + "/reset-code", null);

			assertThat(reset).hasStatus(HttpStatus.NO_CONTENT);
			assertThat(reset).body().isEmpty();
			// the code is gone, and with it the place in new requests; the session ended
			assertThat(codes.linked(person)).isFalse();
			assertThat(jdbc.queryForObject("SELECT count(*) FROM user_code WHERE user_id = ?", Integer.class,
					person.value())).isZero();
			RequestId request = approvals.submit(SubjectRef.of("real-mode", unique("request")), 1, UserId.random(),
					"A request after the reset");
			assertThat(approvals.eligibleApprovers(request)).doesNotContain(person);
			assertThat(approvals.pendingFor(person)).extracting(view -> view.id()).doesNotContain(request.value());
			// the request from before keeps them: it was made with the approvers it had
			assertThat(approvals.eligibleApprovers(earlier)).contains(person);
			assertThat(approvals.pendingFor(person)).extracting(view -> view.id()).contains(earlier.value());
			assertThat(get(session, "/api/auth/me")).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(get(admin, "/api/admin/users")).bodyJson()
				.extractingPath("$[?(@.id == '" + id + "')].ready").asArray().containsExactly(false);

			// the password they have still logs in, at once; the phone is linked again at the login, and then they count
			// again
			MvcTestResult login = login(username, OWN_PASSWORD);
			assertThat(login).hasStatusOk();
			assertThat(login).bodyJson().extractingPath("$.setup").isEqualTo("CODE");
			completeSetup(username, OWN_PASSWORD);
			assertThat(codes.linked(person)).isTrue();
			assertThat(approvals.eligibleApprovers(approvals.submit(SubjectRef.of("real-mode", unique("request")), 1,
					UserId.random(), "A request once linked again"))).contains(person);
			// the request that came while they had no phone keeps the approvers it was made with
			assertThat(approvals.eligibleApprovers(request)).doesNotContain(person);
			assertThat(get(admin, "/api/admin/users")).bodyJson()
				.extractingPath("$[?(@.id == '" + id + "')].ready").asArray().containsExactly(true);

			assertThat(trailEntries(admin, id)).extracting(entry -> entry.get("action")).containsExactly("CODE_LINKED",
					"CODE_RESET", "CODE_LINKED", "PASSWORD_CHANGED", "USER_ADDED");
			assertThat(trailEntries(admin, id)).filteredOn(entry -> "CODE_RESET".equals(entry.get("action"))).first()
				.satisfies(entry -> assertThat(entry).containsEntry("changes", List.of())
					.containsEntry("title", "Added " + username));
		}

		@Test
		void aResetCodeIsOnlyForAPersonWhoGivesCodes() {
			String admin = tokenOf(login(linkedAdmin().username(), OWN_PASSWORD));
			String username = unique("reset");
			MvcTestResult added = post(admin, "/api/admin/users", newUser(username, "TRADER", null));
			String id = read(added, "$.user.id");
			String session = completeSetup(username, read(added, "$.oneTimePassword"));
			int entries = trailEntries(admin, id).size();
			String code = codeOf(admin);
			Map<String, Object> before = codeStateOf(admin);

			MvcTestResult refused = postWith(admin, code, "/api/admin/users/" + id + "/reset-code", null);

			assertThat(refused).hasStatus(HttpStatus.CONFLICT);
			assertThat(refused).bodyJson().extractingPath("$.detail")
				.isEqualTo("Only approvers and admins have a phone linked.");
			assertThat(refused).bodyJson().extractingPath("$.reason").isEqualTo("NO_PHONE_FOR_ROLE");
			// nothing happened to them: no entry, and their session goes on
			assertThat(trailEntries(admin, id)).hasSize(entries);
			assertThat(get(session, "/api/orders")).hasStatusOk();
			// the refusal came before the admin's code was looked at: it was not used up
			assertThat(codeStateOf(admin)).isEqualTo(before);
			assertThat(postWith(admin, code, "/api/admin/users/" + id + "/reset-password", null)).hasStatusOk();
		}

		@Test
		void aResetOfSomeoneWhoIsNotThereIsNotFound() {
			String admin = tokenOf(login(linkedAdmin().username(), OWN_PASSWORD));
			String nobody = UUID.randomUUID().toString();
			String code = codeOf(admin);
			Map<String, Object> before = codeStateOf(admin);

			for (String reset : List.of("reset-password", "reset-code")) {
				for (String sent : List.of(code, wrongCodeFor(keyOf(admin)))) {
					MvcTestResult answer = postWith(admin, sent, "/api/admin/users/" + nobody + "/" + reset, null);

					assertThat(answer).as(reset).hasStatus(HttpStatus.NOT_FOUND);
					assertThat(answer).bodyJson().extractingPath("$.detail").isEqualTo("No user with id " + nobody);
				}
			}
			// looked for before the admin's code was looked at: the right one was not used up, the wrong one not counted
			assertThat(codeStateOf(admin)).isEqualTo(before);
		}

		/**
		 * A stolen password alone does not take an account over: both resets ask for the admin's one-time code, in the
		 * X-One-Time-Code header. No code, or a blank one, is no attempt and is not counted; a wrong one is. A right code
		 * is used up, and the same code again is told as used.
		 */
		@Test
		void aResetTakesTheAdminsCode() {
			AppUser approver = linkedApprover();
			String id = approver.id().value().toString();
			String admin = tokenOf(login(linkedAdmin().username(), OWN_PASSWORD));
			String code = codeOf(admin);
			String hash = passwordHashOf(approver.username());
			int entries = trailEntries(admin, id).size();

			for (String reset : List.of("reset-password", "reset-code")) {
				String uri = "/api/admin/users/" + id + "/" + reset;
				DemoCodes.assertRefusedFor(postWith(admin, null, uri, null), "CODE_REFUSED");
				DemoCodes.assertRefusedFor(postWith(admin, " ", uri, null), "CODE_REFUSED");
			}
			assertThat(codeStateOf(admin)).containsEntry("failures", 0).containsEntry("last_step", null);
			DemoCodes.assertRefusedFor(postWith(admin, wrongCodeFor(keyOf(admin)),
					"/api/admin/users/" + id + "/reset-password", null), "CODE_REFUSED");
			DemoCodes.assertRefusedFor(postWith(admin, wrongCodeFor(keyOf(admin)),
					"/api/admin/users/" + id + "/reset-code", null), "CODE_REFUSED");
			assertThat(codeStateOf(admin)).containsEntry("failures", 2);

			// the password and the phone are as they were, and nothing was recorded
			assertThat(passwordHashOf(approver.username())).isEqualTo(hash);
			assertThat(codes.linked(approver.id())).isTrue();
			assertThat(trailEntries(admin, id)).hasSize(entries);

			assertThat(postWith(admin, code, "/api/admin/users/" + id + "/reset-password", null)).hasStatusOk();
			// the code counted once
			DemoCodes.assertRefusedFor(postWith(admin, code, "/api/admin/users/" + id + "/reset-code", null),
					"CODE_USED");
			assertThat(codes.linked(approver.id())).isTrue();
			assertThat(trailEntries(admin, id)).extracting(entry -> entry.get("action")).containsOnlyOnce("PASSWORD_RESET")
				.doesNotContain("CODE_RESET");
		}

		/** Adding an approver or an admin asks for the admin's code in real use too, and a trader needs none. */
		@Test
		void anApproverOrAnAdminIsAddedOnlyWithTheAdminsCode() {
			String admin = tokenOf(login(linkedAdmin().username(), OWN_PASSWORD));
			String code = codeOf(admin);

			for (String role : List.of("APPROVER", "ADMIN")) {
				String body = newUser(unique("added"), role, role.equals("APPROVER") ? 1 : null);
				DemoCodes.assertRefusedFor(postWith(admin, null, "/api/admin/users", body), "CODE_REFUSED");
				DemoCodes.assertRefusedFor(postWith(admin, wrongCodeFor(keyOf(admin)), "/api/admin/users", body),
						"CODE_REFUSED");
			}
			assertThat(postWith(admin, null, "/api/admin/users", newUser(unique("trader"), "TRADER", null)))
				.hasStatus(HttpStatus.CREATED);

			assertThat(postWith(admin, code, "/api/admin/users", newUser(unique("approver"), "APPROVER", 1)))
				.hasStatus(HttpStatus.CREATED);
		}

		/**
		 * The first admin is the only admin there is, besides the ones a test makes, so these are the only two that count.
		 * Whoever asks, the last active admin is not closed.
		 */
		@Test
		void theLastActiveAdminCannotBeClosed() {
			UUID first = userIdOf(ADMIN_USERNAME).value();

			assertThatThrownBy(() -> administration.close(UUID.randomUUID(), first))
				.isInstanceOfSatisfying(UserRefused.class,
						refused -> assertThat(refused.reason()).isEqualTo(UserRefused.Reason.LAST_ADMIN));

			assertThat(jdbc.queryForObject("SELECT active FROM app_user WHERE id = ?", Boolean.class, first)).isTrue();
		}

		/**
		 * Two admins close each other at the same moment, the only two there are: the first commits only once the second is
		 * waiting behind it, so the two overlap every time. The second counts the admins after the first, finds one, and is
		 * refused, where counting before the first committed would have found two and left none.
		 */
		@Test
		void twoAdminsClosingEachOtherCannotLeaveNone() throws Exception {
			UUID first = userIdOf(ADMIN_USERNAME).value();
			UUID second = linkedAdmin().id().value();
			List<Future<?>> closing = new ArrayList<>();
			try (ExecutorService others = Executors.newSingleThreadExecutor()) {
				transactions.executeWithoutResult(mine -> {
					administration.close(first, second);
					closing.add(others.submit(() -> administration.close(second, first)));
					awaitAWaiterBehindThisTransaction(jdbc);
				});

				assertThatThrownBy(() -> closing.getFirst().get(30, TimeUnit.SECONDS)).hasCauseInstanceOf(UserRefused.class)
					.cause()
					.isInstanceOfSatisfying(UserRefused.class,
							refused -> assertThat(refused.reason()).isEqualTo(UserRefused.Reason.LAST_ADMIN));
			}

			assertThat(jdbc.queryForList("SELECT id FROM app_user WHERE role = 'ADMIN' AND active", UUID.class))
				.containsExactly(first);
		}

		/**
		 * A person chooses a password at the moment an admin gives them a new one-time password: the admin commits first, and
		 * the person's change, which waits for the account behind it, is checked against what the reset left. The password
		 * they give is refused, and does not write over the reset.
		 */
		@Test
		void aPasswordChosenAtTheMomentOfAResetDoesNotUndoIt() throws Exception {
			AppUser person = saved(AppUser.requester(unique("requester"), "Requester", "requester@example.com",
					"+905550000021"), OWN_PASSWORD, false);
			UUID admin = linkedAdmin().id().value();
			String[] oneTimePassword = new String[1];
			List<Future<?>> choosing = new ArrayList<>();
			try (ExecutorService people = Executors.newSingleThreadExecutor()) {
				transactions.executeWithoutResult(mine -> {
					oneTimePassword[0] = administration.resetPassword(admin, person.id().value());
					choosing.add(people.submit(() -> setup.choosePassword(person.id().value(), OWN_PASSWORD,
							"a-password-of-another-kind")));
					awaitAWaiterBehindThisTransaction(jdbc);
				});

				assertThatThrownBy(() -> choosing.getFirst().get(30, TimeUnit.SECONDS)).hasCauseInstanceOf(SetupRefused.class)
					.cause()
					.isInstanceOfSatisfying(SetupRefused.class,
							refused -> assertThat(refused.reason()).isEqualTo(SetupRefused.Reason.WRONG_PASSWORD));
			}

			// the reset stands: the one-time password logs in, and neither password the person tried does
			MvcTestResult login = login(person.username(), oneTimePassword[0]);
			assertThat(login).hasStatusOk();
			assertThat(login).bodyJson().extractingPath("$.setup").isEqualTo("PASSWORD");
			assertThat(login(person.username(), OWN_PASSWORD)).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(login(person.username(), "a-password-of-another-kind")).hasStatus(HttpStatus.UNAUTHORIZED);
		}

		@Test
		void aSetupTokenIssuedBeforeThePasswordWasChosenIsRefused() {
			AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
					"+905550000002", 2), ONE_TIME_PASSWORD, true);
			String stale = tokenOf(login(approver.username(), ONE_TIME_PASSWORD));

			MvcTestResult chosen = post(stale, "/api/auth/password", passwordChange(ONE_TIME_PASSWORD, OWN_PASSWORD));

			assertThat(chosen).hasStatusOk();
			String fresh = read(chosen, "$.accessToken");
			// the token from before is of no use at any step, the ones that open to a setup token included
			assertThat(post(stale, "/api/auth/code/setup", null)).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(post(stale, "/api/auth/code/confirm", codeBody("123456"))).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(post(stale, "/api/auth/password", passwordChange(OWN_PASSWORD, "another-password-of-mine")))
				.hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(get(stale, "/api/auth/me")).hasStatus(HttpStatus.UNAUTHORIZED);
			// the token that the change itself returned carries the new stamp, and is not one of them
			assertThat(get(fresh, "/api/auth/me")).hasStatusOk();
			assertThat(post(fresh, "/api/auth/code/setup", null)).hasStatusOk();
		}
	}

	/** A one-time password works for the lifetime that is set, 72 hours, and never after it; a chosen one never ends. */
	@Nested
	class OneTimePasswordExpiry {

		@Test
		void anExpiredOneTimePasswordIsRefusedWithItsReason() {
			AppUser person = saved(AppUser.requester(unique("requester"), "Requester", "requester@example.com",
					"+905550000021"), OWN_PASSWORD, false);
			UUID admin = linkedAdmin().id().value();
			Instant given = Instant.now();
			clock.hold(given);
			String oneTimePassword = administration.resetPassword(admin, person.id().value());

			clock.hold(given.plus(Duration.ofHours(71)));
			assertThat(login(person.username(), oneTimePassword)).hasStatusOk();

			clock.hold(given.plus(Duration.ofHours(72)).plusSeconds(1));
			MvcTestResult expired = login(person.username(), oneTimePassword);
			assertThat(expired).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(expired).bodyJson().extractingPath("$.reason").isEqualTo("ONE_TIME_PASSWORD_EXPIRED");
		}

		@Test
		void aWrongPasswordStaysAPlainRefusalAfterTheExpiry() throws Exception {
			AppUser person = saved(AppUser.requester(unique("requester"), "Requester", "requester@example.com",
					"+905550000021"), OWN_PASSWORD, false);
			UUID admin = linkedAdmin().id().value();
			Instant given = Instant.now();
			clock.hold(given);
			administration.resetPassword(admin, person.id().value());

			clock.hold(given.plus(Duration.ofHours(73)));
			MvcTestResult wrong = login(person.username(), "not-the-one-time-password");
			MvcTestResult unknown = login(unique("nobody"), "not-the-one-time-password");

			assertThat(wrong).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(wrong).bodyJson().doesNotHavePath("$.reason");
			assertThat(wrong.getResponse().getContentAsString()).isEqualTo(unknown.getResponse().getContentAsString());
		}

		@Test
		void aSetupTokenFromJustBeforeTheExpiryCannotChooseAPasswordAfterIt() {
			AppUser person = saved(AppUser.requester(unique("requester"), "Requester", "requester@example.com",
					"+905550000021"), OWN_PASSWORD, false);
			UUID admin = linkedAdmin().id().value();
			Instant given = Instant.now();
			clock.hold(given);
			String oneTimePassword = administration.resetPassword(admin, person.id().value());
			clock.hold(given.plus(Duration.ofHours(71)));
			String token = read(login(person.username(), oneTimePassword), "$.accessToken");

			clock.hold(given.plus(Duration.ofHours(73)));
			MvcTestResult chosen = post(token, "/api/auth/password", passwordChange(oneTimePassword, OWN_PASSWORD));

			assertThat(chosen).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(chosen).bodyJson().extractingPath("$.reason").isEqualTo("ONE_TIME_PASSWORD_EXPIRED");
			assertThat(passwords.matches(oneTimePassword, users.findById(person.id().value()).orElseThrow().passwordHash()))
				.isTrue();
		}

		@Test
		void aChosenPasswordDoesNotExpire() {
			AppUser person = saved(AppUser.requester(unique("requester"), "Requester", "requester@example.com",
					"+905550000021"), OWN_PASSWORD, false);
			UUID admin = linkedAdmin().id().value();
			Instant given = Instant.now();
			clock.hold(given);
			String oneTimePassword = administration.resetPassword(admin, person.id().value());
			String token = read(login(person.username(), oneTimePassword), "$.accessToken");
			assertThat(post(token, "/api/auth/password", passwordChange(oneTimePassword, OWN_PASSWORD))).hasStatusOk();

			clock.hold(given.plus(Duration.ofDays(400)));
			assertThat(login(person.username(), OWN_PASSWORD)).hasStatusOk();
			assertThat(jdbc.queryForObject("SELECT one_time_password_expires_at FROM app_user WHERE id = ?",
					OffsetDateTime.class, person.id().value())).isNull();
		}

		@Test
		void aUserAnAdminAddsHasAOneTimePasswordThatExpires() {
			UUID admin = linkedAdmin().id().value();
			Instant added = Instant.now();
			clock.hold(added);
			var user = administration.add(admin, new NewUser("Added", unique("added"), "added@example.com",
					"+905550000031", Role.REQUESTER, null));

			clock.hold(added.plus(Duration.ofHours(73)));
			MvcTestResult login = login(user.user().username(), user.oneTimePassword());
			assertThat(login).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(login).bodyJson().extractingPath("$.reason").isEqualTo("ONE_TIME_PASSWORD_EXPIRED");
		}
	}

	/** The credentials a token is issued against, and the changes that end the tokens issued before them. */
	@Nested
	class TokenEndings {

		@Test
		void aLoginThatStartedBeforeAResetCommittedGetsATokenThatTheResetEnded() {
			AppUser person = saved(AppUser.requester(unique("requester"), "Requester", "requester@example.com",
					"+905550000021"), OWN_PASSWORD, false);
			UUID admin = linkedAdmin().id().value();
			String[] oneTimePassword = new String[1];

			String token = tokenOfALoginThatStartedBefore(person.username(), OWN_PASSWORD,
					() -> oneTimePassword[0] = administration.resetPassword(admin, person.id().value()));

			// the reset is committed, and the token, signed for the password it replaced, is of no use
			assertThat(get(token, "/api/auth/me")).hasStatus(HttpStatus.UNAUTHORIZED);
			// a login that starts after the reset counts at once, in the second of the reset or in the next
			assertThat(get(tokenOf(login(person.username(), oneTimePassword[0])), "/api/auth/me")).hasStatusOk();
		}

		@Test
		void aLoginThatStartedBeforeAResetCodeCommittedGetsATokenThatTheResetEnded() {
			AppUser approver = linkedApprover();
			UUID admin = linkedAdmin().id().value();

			String token = tokenOfALoginThatStartedBefore(approver.username(), OWN_PASSWORD,
					() -> administration.resetCode(admin, approver.id().value()));

			assertThat(get(token, "/api/approvals/pending")).hasStatus(HttpStatus.UNAUTHORIZED);
			// a login that starts after it is asked for a phone, and its token counts at once
			MvcTestResult login = login(approver.username(), OWN_PASSWORD);
			assertThat(login).bodyJson().extractingPath("$.setup").isEqualTo("CODE");
			assertThat(get(tokenOf(login), "/api/auth/me")).hasStatusOk();
		}

		@Test
		void aLoginThatStartedBeforeACloseCommittedGetsATokenThatTheCloseEndedWhenTheAccountIsOpenAgain() {
			AppUser person = saved(AppUser.trader(unique("trader"), "Trader", "trader@example.com", "+905550000001"),
					OWN_PASSWORD, false);
			UUID admin = linkedAdmin().id().value();

			String token = tokenOfALoginThatStartedBefore(person.username(), OWN_PASSWORD, () -> {
				administration.close(admin, person.id().value());
				administration.reopen(admin, person.id().value());
			});

			// the account is open again, and the token that was signed before the closing committed stays ended
			assertThat(jdbc.queryForObject("SELECT active FROM app_user WHERE username = ?", Boolean.class,
					person.username())).isTrue();
			assertThat(get(token, "/api/orders")).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(get(tokenOf(login(person.username(), OWN_PASSWORD)), "/api/orders")).hasStatusOk();
		}

		@Test
		void aStepOfTheFirstLoginTakenInASessionThatAResetEndedLinksNothing() {
			AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
					"+905550000002", 2), OWN_PASSWORD, false);
			UUID admin = linkedAdmin().id().value();
			String session = tokenOf(login(approver.username(), OWN_PASSWORD));
			String code = codeFor(read(post(session, "/api/auth/code/setup", null), "$.key"));
			String stamp = stampOf(session);
			// the step was on its way, and had passed the check of its token, when the reset committed
			administration.resetPassword(admin, approver.id().value());

			assertThatThrownBy(() -> setup.confirmCode(approver.id().value(), stamp, code))
				.isInstanceOfSatisfying(SetupRefused.class,
						refused -> assertThat(refused.reason()).isEqualTo(SetupRefused.Reason.NO_ACCOUNT));

			// the right code was not spent on a session that had ended: no phone is linked, and nothing was counted
			assertThat(codes.linked(approver.id())).isFalse();
			assertThat(jdbc.queryForMap("SELECT failures, last_step FROM user_code WHERE user_id = ?",
					approver.id().value())).containsEntry("failures", 0).containsEntry("last_step", null);
		}

		/**
		 * The step passes the check of its stamp and then waits, for the code of the setup that this test holds locked, as
		 * it is held while a code is checked. A reset commits meanwhile. The code is right and the phone is linked, and the
		 * token that the step would answer with is for the credentials the reset left, which the step never proved: it is
		 * refused.
		 */
		@Test
		void aTokenIsNotIssuedForCredentialsThatAResetCommittedWhileTheCodeWasChecked() throws Exception {
			AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
					"+905550000002", 2), OWN_PASSWORD, false);
			UUID admin = linkedAdmin().id().value();
			String session = tokenOf(login(approver.username(), OWN_PASSWORD));
			String code = codeFor(read(post(session, "/api/auth/code/setup", null), "$.key"));
			String stamp = stampOf(session);
			TransactionTemplate resetting = new TransactionTemplate(transactionManager);
			resetting.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
			List<Future<?>> confirming = new ArrayList<>();
			try (ExecutorService others = Executors.newSingleThreadExecutor()) {
				transactions.executeWithoutResult(mine -> {
					userCodes.findForUpdateByUserId(approver.id().value());
					confirming.add(others.submit(() -> setup.confirmCode(approver.id().value(), stamp, code)));
					awaitAWaiterBehindThisTransaction(jdbc);
					resetting.executeWithoutResult(theirs -> administration.resetPassword(admin, approver.id().value()));
				});

				assertThatThrownBy(() -> confirming.getFirst().get(30, TimeUnit.SECONDS))
					.hasCauseInstanceOf(SetupRefused.class)
					.cause()
					.isInstanceOfSatisfying(SetupRefused.class,
							refused -> assertThat(refused.reason()).isEqualTo(SetupRefused.Reason.NO_ACCOUNT));
			}

			assertThat(codes.linked(approver.id())).isTrue();
		}

		@Test
		void twoChangesAtTheSameInstantEndTheTokensBetweenThem() {
			String admin = tokenOf(login(linkedAdmin().username(), OWN_PASSWORD));
			String username = unique("reset");
			MvcTestResult added = post(admin, "/api/admin/users", newUser(username, "TRADER", null));
			String id = read(added, "$.user.id");
			completeSetup(username, read(added, "$.oneTimePassword"));
			// The clock stands still at a moment later than any before it, with more nanoseconds than the database keeps
			Instant at = Instant.now().plusSeconds(5).truncatedTo(ChronoUnit.SECONDS).plusNanos(123_456_789);
			clock.hold(at);

			String first = read(postWithCode(admin, "/api/admin/users/" + id + "/reset-password", null),
					"$.oneTimePassword");
			assertThat(changedAtOf(username)).isEqualTo(at.truncatedTo(ChronoUnit.MICROS));
			String betweenThem = tokenOf(login(username, first));
			assertThat(get(betweenThem, "/api/auth/me")).hasStatusOk();
			String second = read(postWithCode(admin, "/api/admin/users/" + id + "/reset-password", null),
					"$.oneTimePassword");

			// the stamp of the second change is not the first, though the clock has not moved: the token between them ends
			assertThat(changedAtOf(username)).isEqualTo(at.truncatedTo(ChronoUnit.MICROS).plus(1, ChronoUnit.MICROS));
			assertThat(get(betweenThem, "/api/auth/me")).hasStatus(HttpStatus.UNAUTHORIZED);
			assertThat(get(tokenOf(login(username, second)), "/api/auth/me")).hasStatusOk();
		}

		@Test
		void aPasswordChangeAtAMomentOfNanosecondsReturnsATokenThatWorks() {
			AppUser person = saved(AppUser.requester(unique("requester"), "Requester", "requester@example.com",
					"+905550000021"), ONE_TIME_PASSWORD, true);
			Instant at = Instant.now().plusSeconds(5).truncatedTo(ChronoUnit.SECONDS).plusNanos(123_456_789);
			clock.hold(at);
			String setupToken = tokenOf(login(person.username(), ONE_TIME_PASSWORD));

			MvcTestResult chosen = post(setupToken, "/api/auth/password", passwordChange(ONE_TIME_PASSWORD, OWN_PASSWORD));

			// the database keeps microseconds, and the token carries what it keeps: the two are the same moment
			assertThat(chosen).hasStatusOk();
			assertThat(changedAt(person)).isEqualTo(at.truncatedTo(ChronoUnit.MICROS));
			assertThat(get(read(chosen, "$.accessToken"), "/api/auth/me")).hasStatusOk();
		}

		@Test
		void everyChangeThatEndsTheTokensPublishesTokensEndedOnceAndReopeningPublishesNone() {
			String admin = tokenOf(login(linkedAdmin().username(), OWN_PASSWORD));
			String closed = unique("closed");
			String closedId = read(post(admin, "/api/admin/users", newUser(closed, "TRADER", null)), "$.user.id");
			String approver = unique("ended");
			MvcTestResult added = postWithCode(admin, "/api/admin/users", newUser(approver, "APPROVER", 1));
			String approverId = read(added, "$.user.id");

			// closing, and then opening again, which ends nothing
			ended.clear();
			assertThat(post(admin, "/api/admin/users/" + closedId + "/close", null)).hasStatus(HttpStatus.NO_CONTENT);
			assertThat(ended.of(closedId)).hasSize(1);
			assertThat(post(admin, "/api/admin/users/" + closedId + "/reopen", null)).hasStatus(HttpStatus.NO_CONTENT);
			assertThat(ended.of(closedId)).hasSize(1);

			// the two resets
			ended.clear();
			assertThat(postWithCode(admin, "/api/admin/users/" + approverId + "/reset-password", null)).hasStatusOk();
			assertThat(ended.of(approverId)).hasSize(1);
			assertThat(postWithCode(admin, "/api/admin/users/" + approverId + "/reset-code", null))
				.hasStatus(HttpStatus.NO_CONTENT);
			assertThat(ended.of(approverId)).hasSize(2);

			// the person's own password change
			String own = unique("own");
			MvcTestResult ownAdded = post(admin, "/api/admin/users", newUser(own, "TRADER", null));
			String ownId = read(ownAdded, "$.user.id");
			String token = tokenOf(login(own, read(ownAdded, "$.oneTimePassword")));
			// a password that is refused ends nothing, and is made first, while the token still counts
			ended.clear();
			assertThat(post(token, "/api/auth/password", passwordChange("not-the-password", OWN_PASSWORD)))
				.hasStatus(HttpStatus.FORBIDDEN);
			assertThat(ended.all()).isEmpty();
			assertThat(post(token, "/api/auth/password", passwordChange(read(ownAdded, "$.oneTimePassword"), OWN_PASSWORD)))
				.hasStatusOk();
			assertThat(ended.all()).containsExactly(new TokensEnded(UUID.fromString(ownId)));
		}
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
		return postWith(token, null, uri, body);
	}

	/** Posts as the admin with {@code token}, with the code their phone shows now, in the header that asks for it. */
	private MvcTestResult postWithCode(String token, String uri, String body) {
		return postWith(token, codeOf(token), uri, body);
	}

	/** Posts with {@code code} in the header that an admin's change reads it from, or without it when it is null. */
	private MvcTestResult postWith(String token, String code, String uri, String body) {
		var request = mvc.post().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
		if (code != null) {
			request = request.header(DemoCodes.HEADER, code);
		}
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

	/**
	 * The code that the phone of the person with {@code token} shows now, by the application's clock, which the server
	 * accepts: what they used before is forgotten first, as {@code DemoCodes} does when it has to.
	 */
	private String codeOf(String token) {
		UUID person = UUID.fromString(jwtDecoder.decode(token).getSubject());
		jdbc.update("UPDATE user_code SET last_step = NULL, failures = 0, locked_until = NULL WHERE user_id = ?", person);
		return Totp.code(Base32.decode(keyOf(token)), Totp.stepAt(clock.instant()));
	}

	/** The key that the phone of the person with {@code token} took, opened from the secret the server keeps sealed. */
	private String keyOf(String token) {
		UUID person = UUID.fromString(jwtDecoder.decode(token).getSubject());
		return cipher.decrypt(userCodes.findById(person).orElseThrow().sealedSecret());
	}

	/** What the server remembers of the codes of the person with {@code token}: the last step, the failures, the lock. */
	private Map<String, Object> codeStateOf(String token) {
		return jdbc.queryForMap("SELECT last_step, failures, locked_until FROM user_code WHERE user_id = ?",
				UUID.fromString(jwtDecoder.decode(token).getSubject()));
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

	/**
	 * Logs in on another thread while {@code change} is made, and not yet committed, and returns the token the login
	 * got. A login takes no lock: it reads the account as it was, checks the password against it, and signs its token.
	 * The change is held open for the length of the login, so the order is certain, and the clock is moved on to the
	 * next second between the two, so that the token is signed in a later second than the one the change was made in.
	 */
	private String tokenOfALoginThatStartedBefore(String username, String password, Runnable change) {
		Instant second = Instant.now().truncatedTo(ChronoUnit.SECONDS);
		String[] token = new String[1];
		try (ExecutorService people = Executors.newSingleThreadExecutor()) {
			clock.hold(second.plusMillis(900));
			transactions.executeWithoutResult(mine -> {
				change.run();
				clock.hold(second.plusMillis(1_200));
				MvcTestResult login = resultOf(people.submit(() -> login(username, password)));
				assertThat(login).hasStatusOk();
				token[0] = read(login, "$.accessToken");
			});
		}
		finally {
			clock.letGo();
		}
		return token[0];
	}

	private static <T> T resultOf(Future<T> future) {
		try {
			return future.get(30, TimeUnit.SECONDS);
		}
		catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	/** The stamp of the credentials that a token was issued against, null if it carries none. */
	private String stampOf(String token) {
		return jwtDecoder.decode(token).getClaimAsString("stamp");
	}

	/**
	 * A setup token for the person, signed with the application's key, that carries the stamp of the credentials they
	 * have now: the token a login of theirs would be given, but for a step they have taken since.
	 */
	private String setupTokenOf(AppUser person) {
		Map<String, Object> claims = new HashMap<>(Map.of("username", person.username(), "setup", "PASSWORD"));
		jdbc.queryForList("SELECT credentials_changed_at FROM app_user WHERE username = ?", OffsetDateTime.class,
				person.username()).stream().filter(Objects::nonNull)
			.forEach(stamp -> claims.put("stamp", stamp.toInstant().toString()));
		return TestTokens.signed(jwtEncoder, person.id().value(), Instant.now(), claims);
	}

	/** The body of a user to add: the name, the e-mail address and the phone are made from the username. */
	private static String newUser(String username, String role, Integer level) {
		return "{\"displayName\":\"Added " + username + "\",\"username\":\"" + username + "\",\"email\":\""
				+ username + "@example.com\",\"phoneNumber\":\"+905550000123\",\"role\":\"" + role
				+ "\",\"approvalLevel\":" + level + "}";
	}

	/** The entries of the trail about one user, the latest first, as an admin with {@code token} reads them. */
	private List<Map<String, Object>> trailEntries(String token, String userId) {
		MvcTestResult trail = get(token, "/api/audit?limit=200");
		assertThat(trail).hasStatusOk();
		try {
			return JsonPath.read(trail.getResponse().getContentAsString(),
					"$[?(@.subject.type == 'user' && @.subject.id == '" + userId + "')]");
		}
		catch (UnsupportedEncodingException e) {
			throw new IllegalStateException(e);
		}
	}

	/** What the trail says of one user, as text. */
	private String trailText(String token, String userId) {
		return trailEntries(token, userId).toString();
	}

	// The people

	/** An admin with a phone linked and a password of their own, who has nothing to set up; removed after the test. */
	private AppUser linkedAdmin() {
		AppUser admin = saved(AppUser.admin(unique("admin"), "Admin", "admin@example.com", "+905550000003"),
				OWN_PASSWORD, false);
		codes.linkNow(admin.id());
		admins.add(admin.id().value());
		return admin;
	}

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
		return changedAtOf(person.username());
	}

	private Instant changedAtOf(String username) {
		OffsetDateTime changedAt = jdbc.queryForObject("SELECT credentials_changed_at FROM app_user WHERE username = ?",
				OffsetDateTime.class, username);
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

	// The clock

	/** What was published as {@link TokensEnded}, in the order it was. */
	@TestConfiguration(proxyBeanMethods = false)
	static class EndedTokens {

		private final List<TokensEnded> events = new CopyOnWriteArrayList<>();

		@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
		void on(TokensEnded event) {
			events.add(event);
		}

		void clear() {
			events.clear();
		}

		List<TokensEnded> all() {
			return List.copyOf(events);
		}

		List<TokensEnded> of(String userId) {
			return events.stream().filter(event -> event.userId().toString().equals(userId)).toList();
		}
	}

	/** Puts the clock of the application under the control of the tests, which leave it to run unless they hold it. */
	@TestConfiguration(proxyBeanMethods = false)
	static class Clocks {

		@Bean
		@Primary
		SteerableClock steerableClock() {
			return new SteerableClock();
		}
	}

	/**
	 * The clock of the application as it is, ticking in whole microseconds like the database, until a test holds it at a
	 * moment of its choosing: the application reads the clock at every step, so only the tests can put the steps of a
	 * scenario in one second of it for certain. The tokens are still checked for their expiry by the real clock, so a
	 * test holds it in the second it is in.
	 */
	static class SteerableClock extends Clock {

		private final Clock real = Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));

		private volatile Instant held;

		void hold(Instant at) {
			held = at;
		}

		void letGo() {
			held = null;
		}

		@Override
		public Instant instant() {
			Instant at = held;
			return at != null ? at : real.instant();
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}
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

package io.github.dmlpyunus.approvalsystem.identity;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration.KAFKA;
import static io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration.POSTGRES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.dmlpyunus.approvalsystem.ApprovalSystemApplication;
import io.github.dmlpyunus.approvalsystem.audit.AuditTrail;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.modulith.moments.support.Moments;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An admin who forgot their password is given a one-time one by a command run on the server, see {@link AdminRecovery}.
 * The runner's method is called directly here: its run ends the application, and with it these tests.
 * <p>
 * Real use, without the demo data, on a database of its own, as {@link RealModeTests} runs: the other tests share one
 * that holds the demo people, which the application refuses without the demo data. The people of these tests are saved
 * through the repository, and the admins among them are removed with the test, so that the first admin of the database
 * stays its only active one.
 */
@SpringBootTest(properties = { "app.demo.enabled=false", "app.security.jwt-secret=" + RealModeTests.JWT_SECRET,
		"app.security.encryption-key=" + RealModeTests.ENCRYPTION_KEY,
		"app.first-admin.username=" + RealModeTests.ADMIN_USERNAME,
		"app.first-admin.password=" + RealModeTests.ADMIN_PASSWORD, "app.first-admin.name=" + RealModeTests.ADMIN_NAME,
		"app.first-admin.email=" + RealModeTests.ADMIN_EMAIL, "app.first-admin.phone=" + RealModeTests.ADMIN_PHONE })
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class AdminRecoveryTests {

	/** The password the people in these tests have chosen for themselves. */
	static final String OWN_PASSWORD = RealModeTests.OWN_PASSWORD;

	static final Pattern ONE_TIME_PASSWORD = Pattern.compile(RealModeTests.ONE_TIME_PASSWORD_FORMAT);

	static final String DATABASE = newDatabase();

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
	@Autowired UserAdministration administration;
	@Autowired ApplicationEventPublisher events;
	@Autowired TransactionTemplate transactions;
	@Autowired Clock clock;
	@Autowired ApplicationContext context;
	@Autowired AuditTrail auditTrail;

	/** The admins that a test made, who are removed when it ends. */
	final List<UUID> admins = new ArrayList<>();

	@AfterEach
	void removeTheAdmins() {
		for (UUID admin : admins) {
			jdbc.update("DELETE FROM user_code WHERE user_id = ?", admin);
			jdbc.update("DELETE FROM app_user WHERE id = ?", admin);
		}
	}

	@Test
	void anAdminGetsAOneTimePasswordAndLinksTheirPhoneAgain(CapturedOutput output) {
		AppUser admin = linkedAdmin();
		String token = tokenOf(login(admin.username(), OWN_PASSWORD));
		assertThat(me(token)).hasStatusOk();

		assertThat(recoveryOf(admin.username()).recover()).isEqualTo(AdminRecovery.DONE);

		// printed once, on a line of its own on standard output, and nowhere else: not in a log line
		String printed = oneTimePasswordIn(output.getOut());
		assertThat(output.getOut().lines().filter(line -> line.contains(printed)))
			.containsExactly(AdminRecovery.PRINTED.formatted(admin.username(), printed));
		assertThat(output.getAll()).containsOnlyOnce(printed);

		// one entry, by nobody: the server acted
		assertThat(entriesAbout(admin)).singleElement().satisfies(entry -> assertThat(entry)
			.containsEntry("action", "ADMIN_RECOVERED")
			.containsEntry("actor_id", null)
			.containsEntry("title", admin.displayName()));

		// the password they had no longer logs in, and the printed one does, to choose their own first
		assertThat(login(admin.username(), OWN_PASSWORD)).hasStatus(HttpStatus.UNAUTHORIZED);
		MvcTestResult login = login(admin.username(), printed);
		assertThat(login).hasStatusOk();
		assertThat(login).bodyJson().extractingPath("$.setup").isEqualTo("PASSWORD");
		// and then they link their phone again: it was taken away
		assertThat(codes.linked(admin.id())).isFalse();
		MvcTestResult chosen = post(read(login, "$.accessToken"), "/api/auth/password",
				"{\"current\":\"" + printed + "\",\"password\":\"" + OWN_PASSWORD + "\"}");
		assertThat(chosen).hasStatusOk();
		assertThat(chosen).bodyJson().extractingPath("$.setup").isEqualTo("CODE");

		// the token they had ends
		assertThat(me(token)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(auditTrail.check().intact()).isTrue();
	}

	@Test
	void recoveryGivesAPasswordThatExpires(CapturedOutput output) {
		AppUser admin = linkedAdmin();
		Instant before = Instant.now();

		assertThat(recoveryOf(admin.username()).recover()).isEqualTo(AdminRecovery.DONE);

		Instant expires = jdbc.queryForObject("SELECT one_time_password_expires_at FROM app_user WHERE id = ?",
				OffsetDateTime.class, admin.id().value()).toInstant();
		assertThat(expires).isBetween(before.plus(Duration.ofHours(72)), Instant.now().plus(Duration.ofHours(72)));
	}

	@Test
	void aClosedAdminIsGivenOneAndStaysClosed(CapturedOutput output) {
		AppUser admin = linkedAdmin();
		jdbc.update("UPDATE app_user SET active = FALSE WHERE id = ?", admin.id().value());

		assertThat(recoveryOf(admin.username()).recover()).isEqualTo(AdminRecovery.DONE);

		String printed = oneTimePasswordIn(output.getOut());
		assertThat(output.getOut()).contains(AdminRecovery.CLOSED);
		assertThat(jdbc.queryForObject("SELECT active FROM app_user WHERE id = ?", Boolean.class,
				admin.id().value())).isFalse();
		assertThat(login(admin.username(), printed)).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(passwords.matches(printed, passwordHashOf(admin))).isTrue();
		assertThat(codes.linked(admin.id())).isFalse();
		assertThat(entriesAbout(admin)).singleElement().satisfies(entry -> assertThat(entry)
			.containsEntry("action", "ADMIN_RECOVERED")
			.containsEntry("actor_id", null));
	}

	@Test
	void aUsernameThatIsNoAdminIsRefused(CapturedOutput output) {
		AppUser approver = linkedApprover();
		String unknown = unique("nobody");
		Map<String, Object> before = accountOf(approver);
		int recovered = recoveredEntries();

		assertThat(recoveryOf(approver.username()).recover()).isEqualTo(AdminRecovery.REFUSED);
		assertThat(recoveryOf(unknown).recover()).isEqualTo(AdminRecovery.REFUSED);

		// a line each on standard error, which says why; no password anywhere
		assertThat(output.getErr().lines().filter(line -> line.contains(approver.username())))
			.containsExactly(AdminRecovery.NO_ADMIN.formatted(approver.username()));
		assertThat(output.getErr().lines().filter(line -> line.contains(unknown)))
			.containsExactly(AdminRecovery.NO_ADMIN.formatted(unknown));
		assertThat(output.getAll()).doesNotContainPattern(ONE_TIME_PASSWORD);

		// nothing changed, and nothing was recorded
		assertThat(accountOf(approver)).isEqualTo(before);
		assertThat(codes.linked(approver.id())).isTrue();
		assertThat(login(approver.username(), OWN_PASSWORD)).hasStatusOk();
		assertThat(recoveredEntries()).isEqualTo(recovered);
	}

	@Test
	void theDemoDataRefusesIt(CapturedOutput output) {
		AppUser admin = linkedAdmin();
		Map<String, Object> before = accountOf(admin);
		int recovered = recoveredEntries();

		AdminRecovery withTheDemoData = new AdminRecovery(users, administration, events, transactions, clock, context,
				recoveryProfile(), admin.username(), true);
		assertThat(withTheDemoData.recover()).isEqualTo(AdminRecovery.REFUSED);

		assertThat(output.getErr().lines()).contains(AdminRecovery.DEMO_DATA);
		assertThat(output.getAll()).doesNotContainPattern(ONE_TIME_PASSWORD);
		assertThat(accountOf(admin)).isEqualTo(before);
		assertThat(codes.linked(admin.id())).isTrue();
		assertThat(recoveredEntries()).isEqualTo(recovered);
	}

	/**
	 * The application as the command starts it: its own settings and the profile's, without the tests' settings, which
	 * turn the jobs off themselves. It runs beside a backend that is running, on its database, so it opens no port and
	 * starts nothing that sends, expires, reminds, deletes, consumes or hands events over: of the scheduled tasks only
	 * the live streams' keep-alive is left, which has no stream to keep alive. The recovery itself is taken out, as its
	 * run ends the application and with it these tests.
	 */
	@Test
	void theRecoveryProfileOpensNoPortAndStartsNoJobAndNoConsumer() {
		try (ConfigurableApplicationContext recovery = new SpringApplicationBuilder(ApprovalSystemApplication.class)
			.initializers(context -> context.addBeanFactoryPostProcessor(beans -> ((BeanDefinitionRegistry) beans)
				.removeBeanDefinition("adminRecovery")))
			.run("--app.recover-admin=anyone", "--spring.config.location=classpath:/application.yml",
					"--spring.profiles.active=recovery",
					// should the profile not hold, a port that is free, so that the test fails on what it checks
					"--server.port=0", "--spring.datasource.url=" + urlOf(newDatabase()),
					"--spring.datasource.username=" + POSTGRES.getUsername(),
					"--spring.datasource.password=" + POSTGRES.getPassword(),
					"--spring.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers(), "--app.demo.enabled=false",
					"--app.security.jwt-secret=" + RealModeTests.JWT_SECRET,
					"--app.security.encryption-key=" + RealModeTests.ENCRYPTION_KEY,
					"--app.first-admin.username=" + RealModeTests.ADMIN_USERNAME,
					"--app.first-admin.password=" + RealModeTests.ADMIN_PASSWORD,
					"--app.first-admin.name=" + RealModeTests.ADMIN_NAME,
					"--app.first-admin.email=" + RealModeTests.ADMIN_EMAIL,
					"--app.first-admin.phone=" + RealModeTests.ADMIN_PHONE)) {
			assertThat(recovery).isNotInstanceOf(WebApplicationContext.class);
			// Modulith's moments tell the passing of hours and days to listeners, and the application has none
			assertThat(recovery.getBeanProvider(ScheduledTaskHolder.class).stream()
				.flatMap(holder -> holder.getScheduledTasks().stream())
				.map(Object::toString))
				.filteredOn(task -> !task.startsWith(Moments.class.getName()))
				.containsExactly("io.github.dmlpyunus.approvalsystem.notification.LiveUpdates.keepAlive");
			assertThat(recovery.getBean(KafkaListenerEndpointRegistry.class).getAllListenerContainers()).isEmpty();
		}
	}

	@Test
	void theUsernameWithoutTheRecoveryProfileIsRefusedBeforeAnythingStarts() {
		assertThatThrownBy(() -> new AdminRecovery(users, administration, events, transactions, clock, context,
				new MockEnvironment(), "anyone", false))
			.isInstanceOf(IllegalStateException.class)
			.hasMessage(AdminRecovery.NO_PROFILE);
	}

	@Test
	void theRecoveryProfileWithoutAUsernameIsRefusedWithExitCodeOne(CapturedOutput output) {
		assertThat(new AdminRecovery.Missing(context).refuse()).isEqualTo(AdminRecovery.REFUSED);

		assertThat(output.getErr().lines()).containsExactly(AdminRecovery.NO_USERNAME);
	}

	// The command

	private AdminRecovery recoveryOf(String username) {
		return new AdminRecovery(users, administration, events, transactions, clock, context, recoveryProfile(), username,
				false);
	}

	private static MockEnvironment recoveryProfile() {
		MockEnvironment environment = new MockEnvironment();
		environment.setActiveProfiles(AdminRecovery.PROFILE);
		return environment;
	}

	/** The one one-time password in {@code text}. */
	private static String oneTimePasswordIn(String text) {
		Matcher found = ONE_TIME_PASSWORD.matcher(text);
		assertThat(found.find()).as("a one-time password in %s", text).isTrue();
		String password = found.group();
		assertThat(found.find()).as("a second one-time password").isFalse();
		return password;
	}

	// The people

	/** An admin with a phone linked and a password of their own; removed after the test. */
	private AppUser linkedAdmin() {
		AppUser admin = saved(AppUser.admin(unique("admin"), "Admin " + unique("name"), "admin@example.com",
				"+905550000003"));
		codes.linkNow(admin.id());
		admins.add(admin.id().value());
		return admin;
	}

	/** An approver with a phone linked and a password of their own. */
	private AppUser linkedApprover() {
		AppUser approver = saved(AppUser.approver(unique("approver"), "Approver", "approver@example.com",
				"+905550000002", 1));
		codes.linkNow(approver.id());
		return approver;
	}

	private AppUser saved(AppUser person) {
		person.changePassword(passwords.encode(OWN_PASSWORD));
		return users.save(person);
	}

	private Map<String, Object> accountOf(AppUser person) {
		return jdbc.queryForMap("""
				SELECT active, password_hash, password_change_required, credentials_changed_at
				FROM app_user WHERE id = ?""", person.id().value());
	}

	private String passwordHashOf(AppUser person) {
		return jdbc.queryForObject("SELECT password_hash FROM app_user WHERE id = ?", String.class,
				person.id().value());
	}

	/** The entries of the trail about one person, the earliest first, straight from the table. */
	private List<Map<String, Object>> entriesAbout(AppUser person) {
		return jdbc.queryForList("""
				SELECT action, actor_id, title FROM audit_entry
				WHERE subject_type = 'user' AND subject_id = ? ORDER BY seq""", person.id().value().toString());
	}

	private int recoveredEntries() {
		return jdbc.queryForObject("SELECT count(*) FROM audit_entry WHERE action = 'ADMIN_RECOVERED'", Integer.class);
	}

	private static String unique(String prefix) {
		return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
	}

	// The API

	private MvcTestResult login(String username, String password) {
		return mvc.post().uri("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
			.content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}").exchange();
	}

	private String tokenOf(MvcTestResult login) {
		assertThat(login).hasStatusOk();
		return read(login, "$.accessToken");
	}

	private MvcTestResult me(String token) {
		return mvc.get().uri("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.exchange(Duration.ofSeconds(3));
	}

	private MvcTestResult post(String token, String uri, String body) {
		return mvc.post().uri(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
			.contentType(MediaType.APPLICATION_JSON).content(body).exchange();
	}

	// The database

	/** Makes an empty database on the shared PostgreSQL, and returns its name. The application migrates it. */
	private static String newDatabase() {
		String name = "recovery_" + UUID.randomUUID().toString().replace("-", "");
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

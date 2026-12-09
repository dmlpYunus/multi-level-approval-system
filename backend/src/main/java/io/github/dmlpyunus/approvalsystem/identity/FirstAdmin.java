package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.audit.AccountEvent;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Target;
import io.github.dmlpyunus.approvalsystem.audit.AuditAction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

/**
 * Creates the first admin from the environment when the system has no active admin, which is how real use begins:
 * without the demo data nobody exists, and nobody could log in to add anyone. The five values are
 * {@code ADMIN_USERNAME}, {@code ADMIN_PASSWORD}, {@code ADMIN_NAME}, {@code ADMIN_EMAIL} and {@code ADMIN_PHONE}; when
 * one is missing or is not valid the application does not start, and the message says which. The password given is a
 * one-time password: the admin chooses their own, and links a phone, at their first login, as everyone does.
 * <p>
 * It runs at every start and does nothing once an active admin exists, so the variables may be taken out of the
 * environment after the first start. It is not there with the demo data, which has its admin.
 * <p>
 * Before anything else it refuses a database that holds the demo accounts, whatever the values are: the passwords of
 * the demo accounts and the keys of the demo systems are written in the README, so such a database is not one to use
 * without the demo data. Real use starts on an empty one.
 */
@Component
@ConditionalOnBooleanProperty(name = "app.demo.enabled", havingValue = false)
class FirstAdmin implements ApplicationRunner {

	/** What the application says when it is started without the demo data on a database that has it. */
	static final String DEMO_DATABASE = "This database holds the demo data. Without the demo data, use an empty database.";

	private static final Logger log = LoggerFactory.getLogger(FirstAdmin.class);

	private final AppUserRepository users;
	private final PasswordEncoder passwords;
	private final ApplicationEventPublisher events;
	private final Clock clock;
	private final String username;
	private final String password;
	private final String name;
	private final String email;
	private final String phone;

	FirstAdmin(AppUserRepository users, PasswordEncoder passwords, ApplicationEventPublisher events, Clock clock,
			@Value("${app.first-admin.username:}") String username,
			@Value("${app.first-admin.password:}") String password, @Value("${app.first-admin.name:}") String name,
			@Value("${app.first-admin.email:}") String email, @Value("${app.first-admin.phone:}") String phone) {
		this.users = users;
		this.passwords = passwords;
		this.events = events;
		this.clock = clock;
		this.username = username;
		this.password = password;
		this.name = name;
		this.email = email;
		this.phone = phone;
	}

	/**
	 * @throws IllegalStateException when the database holds a demo account, or there is no active admin and the five
	 * values do not describe one
	 */
	@Override
	@Transactional
	public void run(ApplicationArguments arguments) {
		if (users.existsByIdIn(DemoUsers.ALL)) {
			throw new IllegalStateException(DEMO_DATABASE);
		}
		if (users.existsByRoleAndActiveTrue(Role.ADMIN)) {
			return;
		}
		List<String> problems = problems(username, password, name, email, phone);
		if (!problems.isEmpty()) {
			throw new IllegalStateException("There is no active admin, and the first one cannot be created: "
					+ String.join("; ", problems) + ". Set ADMIN_USERNAME, ADMIN_PASSWORD, ADMIN_NAME, ADMIN_EMAIL "
					+ "and ADMIN_PHONE to describe the first admin.");
		}
		AppUser admin = AppUser.admin(username, name, email, phone);
		admin.memberSince(clock.instant());
		admin.changePassword(passwords.encode(password));
		admin.requirePasswordChange();
		users.save(admin);
		events.publishEvent(new AccountEvent(null, AuditAction.ADMIN_CREATED,
				new Target("user", admin.id().value().toString(), admin.displayName()), clock.instant()));
		log.info("Created the first admin {}, who chooses a password of their own at the first login", username);
	}

	/**
	 * What is wrong with the five values, a phrase for each, or nothing when they describe an admin. The password is a
	 * one-time one, but it is a password until it is replaced: a short one would let whoever knows it take the account
	 * before its owner logs in, so it is what a person's own is: at least {@link UserRules#PASSWORD_MIN} characters, at
	 * most {@link UserRules#PASSWORD_MAX_BYTES} bytes in UTF-8, and no NUL character.
	 */
	static List<String> problems(String username, String password, String name, String email, String phone) {
		List<String> problems = new ArrayList<>(UserRules.problems(username, name, email, phone));
		if (UserRules.isMissing(password)) {
			problems.add("the password is missing");
		}
		else if (!UserRules.isWithoutNul(password)) {
			// the login would refuse it, so whoever started with it could never log in
			problems.add("the password must not contain a NUL character");
		}
		else if (password.length() < UserRules.PASSWORD_MIN || !UserRules.fitsTheHash(password)) {
			problems.add("the password must have at least " + UserRules.PASSWORD_MIN + " characters and at most "
					+ UserRules.PASSWORD_MAX_BYTES + " bytes in UTF-8");
		}
		return problems;
	}
}

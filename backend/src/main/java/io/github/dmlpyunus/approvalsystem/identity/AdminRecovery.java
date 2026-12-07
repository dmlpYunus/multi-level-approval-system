package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.audit.AccountEvent;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Target;
import io.github.dmlpyunus.approvalsystem.audit.AuditAction;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.context.annotation.Condition;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Gives an admin who forgot their password a new one-time password, by a command run on the server: the way back in for
 * the only admin, whom no other admin can give one.
 * {@code docker compose run --rm --no-deps backend --spring.profiles.active=recovery --app.recover-admin=<username>}
 * runs it beside the backend that is running, on the same database. The profile, application-recovery.yml, opens no
 * port and starts nothing that the running backend runs: no job, no delivery of messages, no Kafka consumer.
 * <p>
 * It does what an admin's reset of the password and of the code do together: the password the admin had no longer logs
 * in, the tokens they hold are refused at their next call, and at their next login they choose a password of their own
 * and link their phone again. A live stream that the running backend holds open with one of those tokens is not ended
 * by this run, which runs apart from it: it ends at its own time, when its token expires or after half an hour. It
 * works on an admin whose account is active or closed, and opens no account: a closed one stays closed until another
 * admin opens it. The audit trail records it as {@link AuditAction#ADMIN_RECOVERED}, with no actor: the server acted.
 * <p>
 * The one-time password is printed once, to standard output, and is never logged. Then the application ends, with exit
 * code 0 when the admin was given one, and 1, with the reason on a line of standard error, when it was refused: the
 * demo data is on, where the admin has the password of the demo, or no admin has the username. It runs before every
 * other runner, so the run does nothing else.
 * <p>
 * The two settings go together, and each without the other is refused. {@code --app.recover-admin} without the
 * {@code recovery} profile would start a second full backend beside the running one: the constructor fails, before the
 * port opens or a job or a Kafka consumer starts, and the process ends with a non-zero exit code. The {@code recovery}
 * profile without {@code --app.recover-admin} has nothing to do: {@link Missing} says so on a line of standard error
 * and ends the application with exit code 1.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@Conditional(AdminRecovery.Given.class)
class AdminRecovery implements ApplicationRunner {

	/** The profile that turns off everything the running backend runs. */
	static final String PROFILE = "recovery";

	/** The setting that names the admin to recover. */
	static final String SETTING = "app.recover-admin";

	/** The reason on the failed start, when the username is given without the profile. */
	static final String NO_PROFILE = "--app.recover-admin needs --spring.profiles.active=recovery: without it this "
			+ "would start a second backend.";

	/** The reason on standard error, when the profile is active without a username. */
	static final String NO_USERNAME = "The recovery profile needs --app.recover-admin=<username>.";

	/** Whether a username was given. */
	static class Given implements Condition {

		@Override
		public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
			String username = context.getEnvironment().getProperty(SETTING);
			return username != null && !username.isBlank();
		}
	}

	/** Whether none was. */
	static class NotGiven implements Condition {

		@Override
		public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
			return !new Given().matches(context, metadata);
		}
	}

	/** The {@code recovery} profile without a username: refused, and the application ends with exit code 1. */
	@Component
	@Order(Ordered.HIGHEST_PRECEDENCE)
	@Profile(PROFILE)
	@Conditional(NotGiven.class)
	static class Missing implements ApplicationRunner {

		private final ApplicationContext context;

		Missing(ApplicationContext context) {
			this.context = context;
		}

		@Override
		public void run(ApplicationArguments arguments) {
			int code = refuse();
			System.exit(SpringApplication.exit(context, () -> code));
		}

		/** Prints the reason on standard error, and returns {@link #REFUSED}. */
		int refuse() {
			System.err.println(NO_USERNAME);
			return REFUSED;
		}
	}

	/** The exit code when the admin was given a one-time password. */
	static final int DONE = 0;

	/** The exit code when it was refused. */
	static final int REFUSED = 1;

	/** The line on standard output, with the username and the one-time password. */
	static final String PRINTED = "One-time password of %s: %s";

	/** The line on standard output after it, for an admin whose account is closed. */
	static final String CLOSED = "The account is closed: it logs in once another admin opens it again.";

	/** The reason on standard error, with the username, for an unknown username and for one that is no admin's. */
	static final String NO_ADMIN = "No admin has the username %s.";

	/** The reason on standard error with the demo data on. */
	static final String DEMO_DATA = "Not available with the demo data (DEMO_DATA=true).";

	/** The admin who was recovered, and what they are told. Leaves the password out of its text. */
	private record Recovered(String oneTimePassword, boolean active) {

		@Override
		public String toString() {
			return "Recovered[active=" + active + "]";
		}
	}

	private final AppUserRepository users;
	private final UserAdministration administration;
	private final ApplicationEventPublisher events;
	private final TransactionTemplate transactions;
	private final Clock clock;
	private final ApplicationContext context;
	private final String username;
	private final boolean demo;

	AdminRecovery(AppUserRepository users, UserAdministration administration, ApplicationEventPublisher events,
			TransactionTemplate transactions, Clock clock, ApplicationContext context, Environment environment,
			@Value("${app.recover-admin}") String username, @Value("${app.demo.enabled}") boolean demo) {
		// before anything else starts: singletons are created before the port binds, and jobs and consumers start after
		if (!environment.acceptsProfiles(Profiles.of(PROFILE))) {
			throw new IllegalStateException(NO_PROFILE);
		}
		this.users = users;
		this.administration = administration;
		this.events = events;
		this.transactions = transactions;
		this.clock = clock;
		this.context = context;
		this.username = username;
		this.demo = demo;
	}

	/** Recovers the admin, and ends the application with the exit code of {@link #recover}. */
	@Override
	public void run(ApplicationArguments arguments) {
		int code = recover();
		System.exit(SpringApplication.exit(context, () -> code));
	}

	/**
	 * Gives the admin a one-time password and prints it, or prints why not, and returns the exit code: {@link #DONE} or
	 * {@link #REFUSED}. The change and its entry in the audit trail are committed before the password is printed.
	 */
	int recover() {
		if (demo) {
			System.err.println(DEMO_DATA);
			return REFUSED;
		}
		// a username never changes, and an account is never deleted: the id found here is the admin's for good
		Optional<UUID> admin = users.findByUsername(username)
			.filter(user -> user.role() == Role.ADMIN)
			.map(user -> user.id().value());
		if (admin.isEmpty()) {
			System.err.println(NO_ADMIN.formatted(username));
			return REFUSED;
		}
		Recovered recovered = transactions.execute(status -> giveNewPassword(admin.get()));
		System.out.println(PRINTED.formatted(username, recovered.oneTimePassword()));
		if (!recovered.active()) {
			System.out.println(CLOSED);
		}
		return DONE;
	}

	/**
	 * The steps of an admin's reset of the password and of the code, at one moment, on the admin read with a lock, as
	 * every change reads them; the tokens end once. In the caller's transaction.
	 */
	private Recovered giveNewPassword(UUID id) {
		AppUser admin = users.findForUpdateById(id).orElseThrow();
		Instant now = clock.instant();
		String oneTimePassword = administration.newOneTimePassword(admin, now);
		administration.unlinkPhone(admin, now);
		administration.endTokens(admin);
		// last: the trail holds its lock until this transaction commits
		events.publishEvent(new AccountEvent(null, AuditAction.ADMIN_RECOVERED,
				new Target("user", id.toString(), admin.displayName()), now));
		return new Recovered(oneTimePassword, admin.active());
	}
}

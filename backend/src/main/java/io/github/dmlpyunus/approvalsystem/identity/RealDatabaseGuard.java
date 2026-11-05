package io.github.dmlpyunus.approvalsystem.identity;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Refuses a database that is in real use when the demo data is on, the mirror of what {@link FirstAdmin} does for a
 * database that holds the demo data when it is off. The demo data is on unless it is said not to be, so a restart of a
 * real installation that forgot to say so would give its database the demo accounts, with the passwords and keys that are
 * written in the README, and the demo systems.
 * <p>
 * A database is in real use when it has users and none of them is a {@link DemoUsers demo user}. An empty database
 * starts, and so does one that holds the demo accounts and the people an admin added to them. It is a runner, and
 * runners are called before the demo seeders, which wait for the application to be ready, so that nothing is seeded
 * into a database that is refused.
 */
@Component
@ConditionalOnBooleanProperty(name = "app.demo.enabled", matchIfMissing = true)
class RealDatabaseGuard implements ApplicationRunner {

	/** What the application says when it is started with the demo data on a database that has none of it. */
	static final String REAL_DATABASE = "This database is in real use. Start it without the demo data (DEMO_DATA=false).";

	private final AppUserRepository users;

	RealDatabaseGuard(AppUserRepository users) {
		this.users = users;
	}

	/**
	 * @throws IllegalStateException when the database has users and none of them is a demo user
	 */
	@Override
	@Transactional(readOnly = true)
	public void run(ApplicationArguments arguments) {
		if (users.count() > 0 && !users.existsByIdIn(DemoUsers.ALL)) {
			throw new IllegalStateException(REAL_DATABASE);
		}
	}
}

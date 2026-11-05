package io.github.dmlpyunus.approvalsystem;

import static org.awaitility.Awaitility.await;

import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;

/**
 * For the tests that pin a race: knowing that another transaction is held up by the one a test has open. Public, for
 * the tests of other packages.
 */
public final class LockWaits {

	private LockWaits() {
	}

	/**
	 * Waits until a statement of another connection waits for a lock that the transaction of the calling thread holds,
	 * so that a test knows the other transaction is behind its own before it lets its own go on, and the two overlap
	 * every time. Called inside the transaction, with the {@code jdbc} that takes part in it: the connection of the
	 * transaction is the one that is asked for its backend.
	 */
	public static void awaitAWaiterBehindThisTransaction(JdbcTemplate jdbc) {
		int me = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
		await().atMost(Duration.ofSeconds(15)).until(() -> jdbc.queryForObject(
				"SELECT count(*) FROM pg_locks WHERE NOT granted AND ? = ANY(pg_blocking_pids(pid))", Integer.class,
				me) >= 1);
	}
}

package io.github.dmlpyunus.approvalsystem;

import static io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration.POSTGRES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * A database that was running before a migration opens after it without a manual step, and keeps what it held.
 * Plain JUnit: the application's tests start from a database already at the latest version, so this one migrates a
 * schema of its own on the shared PostgreSQL, stopping where the old database stopped.
 */
class MigrationTests {

	static final String SCHEMA = "upgrade_check";

	/** The pinned submission of {@code AuditEntryTest}, as it was stored before titles existed. */
	static final String HASH_OF_OLD_SUBMISSION = "b51942199e6e08d33bdbd56fce300d4ee82388be0765d4b8cb3a41cc1363072b";

	/** The pinned submission with a title and details of {@code AuditEntryTest}, as it was stored before admin changes. */
	static final String HASH_OF_TITLED_SUBMISSION = "f8582f3158c0e4d316ce2b72c2a3ba0b05adb5dbb6e97dcc16ddd83f140da0d1";

	final DriverManagerDataSource database = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
			POSTGRES.getPassword());
	final JdbcTemplate jdbc = new JdbcTemplate(database);

	@Test
	void aDatabaseFromBeforeTitlesUpgradesWithoutManualSteps() {
		jdbc.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
		flyway("10").migrate();
		jdbc.update("""
				INSERT INTO upgrade_check.approval_request (id, subject_type, subject_id, level, requester_id,
						quorum_rule, quorum_rule_count, timeout_seconds, otp_required, sms_enabled, quorum_eligible,
						quorum_required, quorum_automatic, quorum_reduced, submitted_at, deadline, status, version)
				VALUES ('5d1c3f7e-0000-4000-8000-000000000001', 'trade-order', '42', 3,
						'00000000-0000-0000-0000-000000000001', 'COUNT', 2, 1800, false, false, 3, 2, false, false,
						'2026-11-01T10:00:00Z', '2026-11-01T10:30:00Z', 'PENDING_APPROVAL', 0)
				""");
		jdbc.update("""
				INSERT INTO upgrade_check.audit_entry (seq, event_key, occurred_at, recorded_at, action, request_id,
						subject_type, subject_id, actor_id, level, required_approvals, eligible_approvers, deadline,
						bypass, previous_hash, hash)
				VALUES (1, 'request/5d1c3f7e-0000-4000-8000-000000000001/submitted', '2026-11-01T10:00:00.123456Z',
						'2026-11-01T10:00:00.123456Z', 'SUBMITTED', '5d1c3f7e-0000-4000-8000-000000000001',
						'trade-order', '42', '00000000-0000-0000-0000-000000000001', 3, 2, 3, '2026-11-01T10:30:00Z',
						false, repeat('0', 64), ?)
				""", HASH_OF_OLD_SUBMISSION);

		flyway("latest").migrate();

		assertThat(jdbc.queryForObject("SELECT title FROM upgrade_check.approval_request", String.class))
			.isEqualTo("trade-order 42");
		assertThat(jdbc.queryForMap("SELECT title, details, changes, hash FROM upgrade_check.audit_entry"))
			.containsEntry("title", null)
			.containsEntry("details", null)
			.containsEntry("changes", null)
			.containsEntry("hash", HASH_OF_OLD_SUBMISSION);
	}

	@Test
	void aChainFromBeforeAdminChangesKeepsItsEntriesAndOpensForThem() {
		jdbc.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
		flyway("12").migrate();
		// the submission of AuditEntryTest with its title and details, as the chain held it when step 1 ended
		jdbc.update("""
				INSERT INTO upgrade_check.audit_entry (seq, event_key, occurred_at, recorded_at, action, request_id,
						subject_type, subject_id, actor_id, level, required_approvals, eligible_approvers, deadline,
						bypass, previous_hash, title, details, hash)
				VALUES (1, 'request/5d1c3f7e-0000-4000-8000-000000000001/submitted', '2026-11-01T10:00:00.123456Z',
						'2026-11-01T10:00:00.123456Z', 'SUBMITTED', '5d1c3f7e-0000-4000-8000-000000000001',
						'trade-order', '42', '00000000-0000-0000-0000-000000000001', 3, 2, 3, '2026-11-01T10:30:00Z',
						false, repeat('0', 64), ?, ?, ?)
				""", "Bakım \"acil\" duyurusu \\ özel", "[[\"Alıcı\",\"1.200.000\"],[\"Not\",\"satır 1\\u000asatır 2\"]]",
				HASH_OF_TITLED_SUBMISSION);

		flyway("latest").migrate();

		assertThat(jdbc.queryForMap("SELECT title, details, changes, hash FROM upgrade_check.audit_entry"))
			.containsEntry("title", "Bakım \"acil\" duyurusu \\ özel")
			.containsEntry("details", "[[\"Alıcı\",\"1.200.000\"],[\"Not\",\"satır 1\\u000asatır 2\"]]")
			.containsEntry("changes", null)
			.containsEntry("hash", HASH_OF_TITLED_SUBMISSION);
		// an admin change concerns no request
		assertThat(jdbc.queryForObject("""
				SELECT is_nullable FROM information_schema.columns
				WHERE table_schema = 'upgrade_check' AND table_name = 'audit_entry' AND column_name = 'request_id'
				""", String.class)).isEqualTo("YES");
	}

	@Test
	void systemsFromBeforeTypeNamesKeepTheirNameAsTheTurkishOne() {
		jdbc.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
		flyway("18").migrate();
		// the two demo systems, which the migration knows by their ids, and a system an admin connected
		String connected = """
				INSERT INTO upgrade_check.connected_system (id, name, request_type, code, key_hash, webhook_secret,
						active, created_at)
				VALUES (?::uuid, ?, ?, ?, ?, 'secret', true, '2026-11-01T10:00:00Z')
				""";
		jdbc.update(connected, "00000000-0000-0000-0000-0000000000a1", "Duyuru sistemi", "Toplu duyuru",
				"announcement", "a".repeat(64));
		jdbc.update(connected, "00000000-0000-0000-0000-0000000000a2", "Online mağaza", "Fiyat değişikliği",
				"price-change", "b".repeat(64));
		jdbc.update(connected, "5d1c3f7e-0000-4000-8000-0000000000c1", "Kargo", "Kargo iadesi", "cargo",
				"c".repeat(64));

		flyway("latest").migrate();

		String names = "SELECT request_type_tr, request_type_en FROM upgrade_check.connected_system WHERE code = ?";
		assertThat(jdbc.queryForMap(names, "announcement")).containsEntry("request_type_tr", "Toplu duyuru")
			.containsEntry("request_type_en", "Mass announcement");
		assertThat(jdbc.queryForMap(names, "price-change")).containsEntry("request_type_tr", "Fiyat değişikliği")
			.containsEntry("request_type_en", "Price change");
		assertThat(jdbc.queryForMap(names, "cargo")).containsEntry("request_type_tr", "Kargo iadesi")
			.containsEntry("request_type_en", null);
		// either name may be left out, but not both
		String noTurkishName = "UPDATE upgrade_check.connected_system SET request_type_tr = NULL WHERE code = ?";
		assertThat(jdbc.update(noTurkishName, "announcement")).isOne();
		assertThatThrownBy(() -> jdbc.update(noTurkishName, "cargo"))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("connected_system_request_type_named");
	}

	@Test
	void theRequestListsAndTheReminderJobReadByIndexes() {
		jdbc.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");

		flyway("latest").migrate();

		String index = "SELECT indexdef FROM pg_indexes WHERE schemaname = 'upgrade_check' AND indexname = ?";
		// a requester's requests, the latest submitted first
		assertThat(jdbc.queryForObject(index, String.class, "approval_request_requester_idx")).isEqualTo(
				"CREATE INDEX approval_request_requester_idx ON upgrade_check.approval_request USING btree "
						+ "(requester_id, submitted_at DESC)");
		// the requests with a status, the latest submitted first
		assertThat(jdbc.queryForObject(index, String.class, "approval_request_status_idx")).isEqualTo(
				"CREATE INDEX approval_request_status_idx ON upgrade_check.approval_request USING btree "
						+ "(status, submitted_at DESC)");
		// an approver's decisions since a moment
		assertThat(jdbc.queryForObject(index, String.class, "approval_decision_approver_idx")).isEqualTo(
				"CREATE INDEX approval_decision_approver_idx ON upgrade_check.approval_decision USING btree "
						+ "(approver_id, decided_at)");
		// the pending requests that may still be reminded, by their deadline
		assertThat(jdbc.queryForObject(index, String.class, "approval_request_reminder_idx")).isEqualTo(
				"CREATE INDEX approval_request_reminder_idx ON upgrade_check.approval_request USING btree (deadline) "
						+ "WHERE ((status = 'PENDING_APPROVAL'::text) AND (second_reminded_at IS NULL))");
	}

	@Test
	void completedEventPublicationsAreDeletedAndTheOthersKept() {
		jdbc.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
		flyway("19").migrate();
		String publication = """
				INSERT INTO upgrade_check.event_publication (id, listener_id, event_type, serialized_event,
						publication_date, completion_date, status)
				VALUES (?::uuid, 'listener', 'event', '{}', '2026-11-01T10:00:00Z', ?::timestamptz, ?)
				""";
		jdbc.update(publication, "5d1c3f7e-0000-4000-8000-0000000000e1", "2026-11-01T10:00:01Z", "COMPLETED");
		jdbc.update(publication, "5d1c3f7e-0000-4000-8000-0000000000e2", null, "FAILED");
		jdbc.update(publication, "5d1c3f7e-0000-4000-8000-0000000000e3", null, "PUBLISHED");
		jdbc.update(publication, "5d1c3f7e-0000-4000-8000-0000000000e4", "2026-11-01T10:00:01Z", "ABANDONED");

		flyway("latest").migrate();

		// what is still on its way, or failed, is handed over again, and what was given up on stays on record
		assertThat(jdbc.queryForList("SELECT status FROM upgrade_check.event_publication ORDER BY id", String.class))
			.containsExactly("FAILED", "PUBLISHED", "ABANDONED");
	}

	@Test
	void codesFromBeforeTheLockCountHaveNeverBeenLocked() {
		jdbc.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
		flyway("20").migrate();
		String person = "5d1c3f7e-0000-4000-8000-0000000000f1";
		jdbc.update("""
				INSERT INTO upgrade_check.app_user (id, username, display_name, email, phone_number, role, active)
				VALUES (?::uuid, 'locked-once', 'Locked Once', 'l@example.com', '+900000000000', 'ADMIN', true)
				""", person);
		jdbc.update("""
				INSERT INTO upgrade_check.user_code (user_id, secret, linked_at, locked_until)
				VALUES (?::uuid, 'sealed', '2026-11-01T10:00:00Z', '2026-11-01T11:00:00Z')
				""", person);

		flyway("latest").migrate();

		assertThat(jdbc.queryForObject("SELECT locks FROM upgrade_check.user_code WHERE user_id = ?::uuid",
				Integer.class, person)).isZero();
		assertThatThrownBy(() -> jdbc.update("UPDATE upgrade_check.user_code SET locks = -1"))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void passwordsFromBeforeTheExpiryNeverExpire() {
		jdbc.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
		flyway("21").migrate();
		jdbc.update("""
				INSERT INTO upgrade_check.app_user (id, username, display_name, email, phone_number, role, active,
					password_change_required)
				VALUES ('5d1c3f7e-0000-4000-8000-0000000000f2'::uuid, 'waiting', 'Waiting', 'w@example.com',
					'+900000000000', 'TRADER', true, true)
				""");

		flyway("latest").migrate();

		assertThat(jdbc.queryForObject("SELECT one_time_password_expires_at FROM upgrade_check.app_user", Object.class))
			.isNull();
	}

	@Test
	void messagesFromBeforeTheAlertsOfAdminsChangesKeepTheirRequestAndSuchAnAlertHasNone() {
		jdbc.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
		flyway("22").migrate();
		String request = "5d1c3f7e-0000-4000-8000-0000000000d1";
		jdbc.update("""
				INSERT INTO upgrade_check.notification_message (id, event_key, kind, channel, recipient_id,
					recipient_name, address, request_id, request_type, request_title, deadline, created_at, delivery,
					give_up_at)
				VALUES ('5d1c3f7e-0000-4000-8000-0000000000d2'::uuid, ?, 'NEW_REQUEST', 'EMAIL',
					'00000000-0000-0000-0000-000000000014'::uuid, 'Mert Kaya', 'approver4@example.com', ?::uuid,
					'announcement', 'Bakım duyurusu', '2026-11-01T10:30:00Z', '2026-11-01T10:00:00Z', 'SENT',
					'2026-11-01T10:30:00Z')
				""", request + "/NEW_REQUEST", request);

		flyway("latest").migrate();

		// a message about a request keeps it, and holds nothing of an admin's change
		assertThat(jdbc.queryForMap("""
				SELECT request_type, request_title, actor_name, action, target_type, target_name
				FROM upgrade_check.notification_message"""))
			.containsEntry("request_type", "announcement")
			.containsEntry("request_title", "Bakım duyurusu")
			.containsEntry("actor_name", null)
			.containsEntry("action", null)
			.containsEntry("target_type", null)
			.containsEntry("target_name", null);
		// an alert of an admin's change is about no request: it keeps who made which change, and to what
		String alert = """
				INSERT INTO upgrade_check.notification_message (id, event_key, kind, channel, recipient_id,
					recipient_name, address, actor_name, action, target_type, target_name, created_at, delivery,
					give_up_at)
				VALUES (gen_random_uuid(), ?, ?, 'SMS', '00000000-0000-0000-0000-000000000016'::uuid, 'Umut Aydın',
					'+905550000016', ?, 'USER_ADDED', 'user', 'Zeynep Çelik', now(), 'NO_SENDER',
					now() + interval '1 day')
				""";
		assertThat(jdbc.update(alert, "change-1", "ADMIN_ACTION", "Ikinci Yönetici")).isOne();
		// it says who made the change; and a message of any other kind is about a request
		assertThatThrownBy(() -> jdbc.update(alert, "change-2", "ADMIN_ACTION", null))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("notification_message_about");
		assertThatThrownBy(() -> jdbc.update(alert, "change-3", "BYPASS", "Ikinci Yönetici"))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("notification_message_about");
		// and never both: an alert of a change with a request is refused, and so is a message of a request that says
		// who made a change
		String both = """
				INSERT INTO upgrade_check.notification_message (id, event_key, kind, channel, recipient_id,
					recipient_name, address, request_id, request_type, request_title, deadline, actor_name, action,
					target_type, target_name, created_at, delivery, give_up_at)
				VALUES (gen_random_uuid(), ?, ?, 'EMAIL', '00000000-0000-0000-0000-000000000016'::uuid, 'Umut Aydın',
					'admin@example.com', ?::uuid, 'announcement', 'Bakım duyurusu', now() + interval '30 minutes',
					'Ikinci Yönetici', 'USER_ADDED', 'user', 'Zeynep Çelik', now(), 'WAITING',
					now() + interval '1 day')
				""";
		assertThatThrownBy(() -> jdbc.update(both, "both-1", "ADMIN_ACTION", request))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("notification_message_about");
		assertThatThrownBy(() -> jdbc.update(both, "both-2", "BYPASS", request))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("notification_message_about");
		// one fact too many is enough: a request's id on an alert, an admin's name on a message of a request
		String alertWithARequest = """
				INSERT INTO upgrade_check.notification_message (id, event_key, kind, channel, recipient_id,
					recipient_name, address, request_id, actor_name, action, target_type, target_name, created_at,
					delivery, give_up_at)
				VALUES (gen_random_uuid(), 'both-3', 'ADMIN_ACTION', 'SMS', '00000000-0000-0000-0000-000000000016'::uuid,
					'Umut Aydın', '+905550000016', ?::uuid, 'Ikinci Yönetici', 'USER_ADDED', 'user', 'Zeynep Çelik',
					now(), 'NO_SENDER', now() + interval '1 day')
				""";
		assertThatThrownBy(() -> jdbc.update(alertWithARequest, request))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("notification_message_about");
		String requestWithAnActor = """
				INSERT INTO upgrade_check.notification_message (id, event_key, kind, channel, recipient_id,
					recipient_name, address, request_id, request_type, request_title, deadline, actor_name, created_at,
					delivery, give_up_at)
				VALUES (gen_random_uuid(), 'both-4', 'NEW_REQUEST', 'EMAIL', '00000000-0000-0000-0000-000000000014'::uuid,
					'Mert Kaya', 'approver4@example.com', ?::uuid, 'announcement', 'Bakım duyurusu',
					now() + interval '30 minutes', 'Ikinci Yönetici', now(), 'WAITING', now() + interval '30 minutes')
				""";
		assertThatThrownBy(() -> jdbc.update(requestWithAnActor, request))
			.isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("notification_message_about");
	}

	/** The application's migrations, up to {@code target}, applied to the schema of this test. */
	private Flyway flyway(String target) {
		return Flyway.configure().dataSource(database).schemas(SCHEMA).locations("classpath:db/migration")
			.target(target).load();
	}
}

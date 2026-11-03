package io.github.dmlpyunus.approvalsystem.audit;

import static io.github.dmlpyunus.approvalsystem.audit.AuditAction.APPROVED;
import static io.github.dmlpyunus.approvalsystem.audit.AuditAction.DECIDED;
import static io.github.dmlpyunus.approvalsystem.audit.AuditAction.SUBMITTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.Decision.Verdict;
import io.github.dmlpyunus.approvalsystem.approval.Detail;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

/**
 * The trail as the application fills it, against the real policies and demo approvers. The database is shared
 * with the other tests, so each test looks at its own requests only.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuditTrailTests {

	static final String TITLE = "Test request";
	static final UserId TRADER = new UserId(DemoUsers.TRADER);
	static final UserId APPROVER_3 = new UserId(DemoUsers.APPROVER_LEVEL_3);
	static final UserId APPROVER_5 = new UserId(DemoUsers.APPROVER_LEVEL_5);
	static final UserId ADMIN = new UserId(DemoUsers.ADMIN);

	@Autowired ApprovalService approvals;
	@Autowired AuditTrail trail;
	@Autowired JdbcTemplate jdbc;

	@Test
	void everyStepOfARequestIsRecordedInOrder() {
		// level 3: two approvals from the approvers at level 3 or above
		RequestId id = approvals.submit(newOrder(), 3, TRADER, TITLE);
		approvals.approve(id, APPROVER_3, "Usual amount for this trader");
		approvals.approve(id, APPROVER_5);

		List<AuditEntryView> entries = trail.ofRequest(id.value());

		assertThat(entries).extracting(AuditEntryView::action).containsExactly(SUBMITTED, DECIDED, DECIDED, APPROVED);
		assertThat(entries.getFirst()).satisfies(submitted -> {
			assertThat(submitted.actorId()).isEqualTo(DemoUsers.TRADER);
			assertThat(submitted.level()).isEqualTo(3);
			assertThat(submitted.requiredApprovals()).isEqualTo(2);
			// other tests add approvers to the shared database: compare with what the engine counted
			assertThat(submitted.eligibleApprovers()).isEqualTo(approvals.eligibleApprovers(id).size());
			assertThat(submitted.deadline()).isAfter(submitted.occurredAt());
		});
		assertThat(entries.get(1)).satisfies(decided -> {
			assertThat(decided.actorId()).isEqualTo(DemoUsers.APPROVER_LEVEL_3);
			assertThat(decided.verdict()).isEqualTo(Verdict.APPROVE);
			assertThat(decided.reason()).isEqualTo("Usual amount for this trader");
		});
		// the quorum approved it, not a person
		assertThat(entries.getLast().actorId()).isNull();
		assertThat(entries.getLast().bypass()).isFalse();
		assertThat(entries).extracting(AuditEntryView::seq).isSorted();
		assertThat(trail.check().intact()).isTrue();
	}

	@Test
	void anAutomaticApprovalShowsWhoAskedForIt() {
		RequestId id = approvals.submit(newOrder(), 0, TRADER, TITLE);

		assertThat(trail.ofRequest(id.value())).satisfiesExactly(
				submitted -> {
					assertThat(submitted.action()).isEqualTo(SUBMITTED);
					assertThat(submitted.actorId()).isEqualTo(DemoUsers.TRADER);
					assertThat(submitted.requiredApprovals()).isZero();
					assertThat(submitted.deadline()).isNull();
				},
				approved -> {
					assertThat(approved.action()).isEqualTo(APPROVED);
					assertThat(approved.actorId()).isNull();
				});
	}

	@Test
	void aSubmissionRecordsItsTitleAndDetails() {
		String title = "Bakım \"acil\" duyurusu \\ özel";
		List<Detail> details = List.of(new Detail("Alıcı", "1.200.000"), new Detail("Not", "satır 1\nsatır 2"));
		RequestId id = approvals.submit(newOrder(), 3, TRADER, title, details);
		approvals.approve(id, APPROVER_3);

		List<AuditEntryView> entries = trail.ofRequest(id.value());

		assertThat(entries).extracting(AuditEntryView::action).containsExactly(SUBMITTED, DECIDED);
		assertThat(entries.getFirst()).satisfies(submitted -> {
			assertThat(submitted.title()).isEqualTo(title);
			assertThat(submitted.details()).isEqualTo(details);
		});
		// the title follows the request through its trail; the details stay with the submission
		assertThat(entries.getLast()).satisfies(decided -> {
			assertThat(decided.title()).isEqualTo(title);
			assertThat(decided.details()).isNull();
		});
		assertThat(trail.latest(null, 50)).filteredOn(entry -> entry.requestId().equals(id.value()))
			.hasSize(2).extracting(AuditEntryView::title).containsOnly(title);
		// recomputed from the stored text, which has to be exactly what was sent
		assertThat(trail.check().intact()).isTrue();
	}

	@Test
	void anAdminWhoApprovesAloneIsFlagged() {
		RequestId id = approvals.submit(newOrder(), 5, TRADER, TITLE);

		approvals.bypass(id, ADMIN, "No approver at level 5 this week");

		assertThat(trail.ofRequest(id.value()).getLast()).satisfies(approved -> {
			assertThat(approved.action()).isEqualTo(APPROVED);
			assertThat(approved.actorId()).isEqualTo(DemoUsers.ADMIN);
			assertThat(approved.bypass()).isTrue();
			assertThat(approved.reason()).isEqualTo("No approver at level 5 this week");
		});
	}

	@Test
	void theDatabaseRefusesChangesAndRemovals() {
		RequestId id = approvals.submit(newOrder(), 3, TRADER, TITLE);
		long seq = trail.ofRequest(id.value()).getFirst().seq();

		assertThatThrownBy(() -> jdbc.update("UPDATE audit_entry SET reason = 'edited' WHERE seq = ?", seq))
			.isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
		assertThatThrownBy(() -> jdbc.update("DELETE FROM audit_entry WHERE seq = ?", seq))
			.isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
	}

	@Test
	void anEntryChangedBehindTheDatabasesBackBreaksTheChainThere() {
		RequestId id = approvals.submit(newOrder(), 3, TRADER, TITLE);
		approvals.reject(id, APPROVER_3, "Not this week");
		AuditEntryView decided = trail.ofRequest(id.value()).get(1);
		assertThat(trail.check().intact()).isTrue();

		// what someone with full access to the database could do
		jdbc.execute("ALTER TABLE audit_entry DISABLE TRIGGER audit_entry_append_only");
		try {
			jdbc.update("UPDATE audit_entry SET reason = 'Approved, actually' WHERE seq = ?", decided.seq());

			ChainCheck check = trail.check();

			assertThat(check.intact()).isFalse();
			assertThat(check.brokenAt()).isEqualTo(decided.seq());
			assertThat(check.entries()).isEqualTo(decided.seq() - 1);
		}
		finally {
			// the database is shared with the other tests: put it back
			jdbc.update("UPDATE audit_entry SET reason = ? WHERE seq = ?", decided.reason(), decided.seq());
			jdbc.execute("ALTER TABLE audit_entry ENABLE TRIGGER audit_entry_append_only");
		}
		assertThat(trail.check().intact()).isTrue();
	}

	@Test
	void pagesGoBackFromTheLatestEntry() {
		// three entries at least, so that a second page of two exists
		approvals.submit(newOrder(), 3, TRADER, TITLE);
		approvals.submit(newOrder(), 3, TRADER, TITLE);
		approvals.submit(newOrder(), 3, TRADER, TITLE);

		List<AuditEntryView> latest = trail.latest(null, 2);
		List<AuditEntryView> before = trail.latest(latest.getLast().seq(), 2);

		assertThat(latest).extracting(AuditEntryView::seq).isSortedAccordingTo((a, b) -> Long.compare(b, a));
		assertThat(before.getFirst().seq()).isEqualTo(latest.getLast().seq() - 1);
	}

	static SubjectRef newOrder() {
		return SubjectRef.of("trade-order", UUID.randomUUID().toString());
	}
}

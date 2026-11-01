package io.github.dmlpyunus.approvalsystem.audit;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.approval.Decision.Verdict;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

class AuditEntryTest {

	static final Instant NOW = Instant.parse("2026-11-01T10:00:00.123456789Z");
	static final UUID REQUEST = UUID.fromString("5d1c3f7e-0000-4000-8000-000000000001");
	static final SubjectRef ORDER = SubjectRef.of("trade-order", "42");
	static final UUID TRADER = UUID.fromString("00000000-0000-0000-0000-000000000001");
	static final UUID APPROVER = UUID.fromString("00000000-0000-0000-0000-000000000013");

	static AuditFact submitted() {
		return AuditFact.submitted(REQUEST, ORDER, NOW, TRADER, 3, 2, 3, Instant.parse("2026-11-01T10:30:00Z"));
	}

	static AuditFact decided(String reason) {
		return AuditFact.decided(REQUEST, ORDER, NOW, APPROVER, Verdict.APPROVE, reason);
	}

	@Test
	void theFirstEntryFollowsTheGenesisHash() {
		AuditEntry first = AuditEntry.after(null, submitted(), NOW);

		assertThat(first.seq()).isEqualTo(1);
		assertThat(first.previousHash()).isEqualTo(AuditEntry.GENESIS);
		assertThat(first.hash()).matches("[0-9a-f]{64}").isEqualTo(first.expectedHash());
	}

	@Test
	void eachEntryStoresTheHashOfThePreviousOne() {
		AuditEntry first = AuditEntry.after(null, submitted(), NOW);
		AuditEntry second = AuditEntry.after(first, decided(null), NOW);

		assertThat(second.seq()).isEqualTo(2);
		assertThat(second.previousHash()).isEqualTo(first.hash());
		assertThat(second.hash()).isNotEqualTo(first.hash()).isEqualTo(second.expectedHash());
	}

	@Test
	void timesAreKeptToTheMicrosecondLikeTheDatabase() {
		AuditEntryView entry = AuditEntry.after(null, submitted(), NOW).view();

		assertThat(entry.occurredAt()).isEqualTo(Instant.parse("2026-11-01T10:00:00.123456Z"));
		assertThat(entry.recordedAt()).isEqualTo(Instant.parse("2026-11-01T10:00:00.123456Z"));
	}

	@Test
	void theHashIsTakenOverAnUnambiguousJsonArrayOfEveryField() {
		String reason = "Line one\nLine \"two\" \\ end\u0001";
		AuditEntry entry = AuditEntry.after(null, decided(reason), NOW);

		List<?> fields = JsonMapper.shared().readValue(entry.canonical(), List.class);

		assertThat(fields).hasSize(17);
		assertThat(fields.get(0)).isEqualTo(1);
		assertThat(fields.get(1)).isEqualTo("request/" + REQUEST + "/decision/" + APPROVER);
		assertThat(fields.get(2)).isEqualTo("2026-11-01T10:00:00.123456Z");
		assertThat(fields.get(4)).isEqualTo("DECIDED");
		assertThat(fields.get(13)).isEqualTo("APPROVE");
		assertThat(fields.get(14)).isEqualTo(reason);
		assertThat(fields.get(15)).isEqualTo(false);
		assertThat(fields.get(16)).isEqualTo(AuditEntry.GENESIS);
	}

	@Test
	void theHashFormatStaysTheSame() {
		// stored hashes must stay verifiable: a change here needs a new chain, not a new expected value
		AuditEntry entry = AuditEntry.after(null, submitted(), NOW);

		assertThat(entry.canonical()).isEqualTo("[1,\"request/5d1c3f7e-0000-4000-8000-000000000001/submitted\","
				+ "\"2026-11-01T10:00:00.123456Z\",\"2026-11-01T10:00:00.123456Z\",\"SUBMITTED\","
				+ "\"5d1c3f7e-0000-4000-8000-000000000001\",\"trade-order\",\"42\",\"00000000-0000-0000-0000-000000000001\","
				+ "3,2,3,\"2026-11-01T10:30:00Z\",null,null,false,\"" + AuditEntry.GENESIS + "\"]");
		assertThat(entry.hash()).isEqualTo(HASH_OF_SUBMITTED);
	}

	@Test
	void aChangedFieldNoLongerMatchesItsHash() {
		AuditEntry original = AuditEntry.after(null, decided("Usual amount"), NOW);
		AuditEntry altered = AuditEntry.after(null, decided("Unusual amount"), NOW);

		assertThat(altered.expectedHash()).isNotEqualTo(original.hash());
	}

	/** SHA-256 of the canonical form above, computed outside this code base. */
	static final String HASH_OF_SUBMITTED = "b51942199e6e08d33bdbd56fce300d4ee82388be0765d4b8cb3a41cc1363072b";
}

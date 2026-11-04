package io.github.dmlpyunus.approvalsystem.audit;

import static io.github.dmlpyunus.approvalsystem.audit.AuditAction.PASSWORD_RESET;
import static io.github.dmlpyunus.approvalsystem.audit.AuditAction.USER_CHANGED;
import static io.github.dmlpyunus.approvalsystem.audit.AuditAction.USER_CLOSED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.dmlpyunus.approvalsystem.approval.Decision.Verdict;
import io.github.dmlpyunus.approvalsystem.approval.Detail;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Target;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

class AuditEntryTest {

	static final Instant NOW = Instant.parse("2026-11-01T10:00:00.123456789Z");
	static final UUID REQUEST = UUID.fromString("5d1c3f7e-0000-4000-8000-000000000001");
	static final SubjectRef ORDER = SubjectRef.of("trade-order", "42");
	static final UUID TRADER = UUID.fromString("00000000-0000-0000-0000-000000000001");
	static final UUID APPROVER = UUID.fromString("00000000-0000-0000-0000-000000000013");
	static final String TITLE = "Bakım \"acil\" duyurusu \\ özel";
	static final List<Detail> DETAILS = List.of(new Detail("Alıcı", "1.200.000"),
			new Detail("Not", "satır 1\nsatır 2"));
	static final UUID ADMIN = UUID.fromString("00000000-0000-0000-0000-000000000099");
	static final UUID ADMIN_CHANGE = UUID.fromString("5d1c3f7e-0000-4000-8000-0000000000bb");
	static final Target AYSE = new Target("user", "5d1c3f7e-0000-4000-8000-0000000000aa", "Ayşe Şahin");
	static final List<Change> AYSE_CHANGES = List.of(new Change("email", "a@example.com", "b@example.com"),
			new Change("approvalLevel", null, "3"));

	/** A submission recorded before titles existed. */
	static AuditFact submitted() {
		return submitted(null, null);
	}

	static AuditFact submitted(String title, List<Detail> details) {
		return AuditFact.submitted(REQUEST, ORDER, NOW, TRADER, 3, 2, 3, Instant.parse("2026-11-01T10:30:00Z"), title,
				details);
	}

	static AuditFact decided(String reason) {
		return AuditFact.decided(REQUEST, ORDER, NOW, APPROVER, Verdict.APPROVE, reason);
	}

	static AuditFact adminChange(AuditAction action, Target target, List<Change> changes) {
		return AuditFact.adminChange(ADMIN_CHANGE, new AdminChange(ADMIN, action, target, changes, NOW));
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
		AuditEntryView entry = AuditEntry.after(null, submitted(), NOW).view(null);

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
	void aSubmissionWithATitleHashesItsTitleAndDetails() {
		AuditEntry entry = AuditEntry.after(null, submitted(TITLE, DETAILS), NOW);

		// the pinned submission above, with the title and the details added to its array after the previous hash
		assertThat(entry.canonical()).isEqualTo("[1,\"request/5d1c3f7e-0000-4000-8000-000000000001/submitted\","
				+ "\"2026-11-01T10:00:00.123456Z\",\"2026-11-01T10:00:00.123456Z\",\"SUBMITTED\","
				+ "\"5d1c3f7e-0000-4000-8000-000000000001\",\"trade-order\",\"42\",\"00000000-0000-0000-0000-000000000001\","
				+ "3,2,3,\"2026-11-01T10:30:00Z\",null,null,false,\"" + AuditEntry.GENESIS + "\","
				+ "\"Bakım \\\"acil\\\" duyurusu \\\\ özel\","
				+ "[[\"Alıcı\",\"1.200.000\"],[\"Not\",\"satır 1\\u000asatır 2\"]]]");
		assertThat(entry.hash()).isEqualTo(HASH_OF_TITLED_SUBMISSION).isEqualTo(entry.expectedHash());
	}

	@Test
	void aTitledSubmissionWithoutDetailsHashesAnEmptyArray() {
		AuditEntry entry = AuditEntry.after(null, submitted("Bakım duyurusu", List.of()), NOW);

		assertThat(entry.canonical()).endsWith("\"" + AuditEntry.GENESIS + "\",\"Bakım duyurusu\",[]]");
		assertThat(entry.view("Bakım duyurusu").details()).isEmpty();
	}

	@Test
	void aSubmissionFromBeforeTitlesShowsNeitherTitleNorDetails() {
		AuditEntryView submitted = AuditEntry.after(null, submitted(), NOW).view(null);

		assertThat(submitted.title()).isNull();
		assertThat(submitted.details()).isNull();
	}

	@Test
	void aChangedFieldNoLongerMatchesItsHash() {
		AuditEntry original = AuditEntry.after(null, decided("Usual amount"), NOW);
		AuditEntry altered = AuditEntry.after(null, decided("Unusual amount"), NOW);

		assertThat(altered.expectedHash()).isNotEqualTo(original.hash());
	}

	@Test
	void changingATitleOrADetailBreaksTheHash() {
		AuditEntry original = AuditEntry.after(null, submitted(TITLE, DETAILS), NOW);
		Detail recipient = DETAILS.getFirst();
		Detail note = DETAILS.getLast();

		List<String> alteredHashes = Stream.of(
				submitted("Bakım duyurusu", DETAILS),
				submitted(TITLE, List.of(new Detail("Alıcı", "1.200.001"), note)),
				submitted(TITLE, List.of(new Detail("Alici", "1.200.000"), note)),
				submitted(TITLE, List.of(note, recipient)),
				submitted(TITLE, List.of(recipient)),
				submitted(TITLE, List.of()),
				submitted()).map(fact -> AuditEntry.after(null, fact, NOW).expectedHash()).toList();

		assertThat(alteredHashes).doesNotContain(original.hash());
	}

	@Test
	void detailsAddedToAnEntryWithoutATitleBreakTheHash() {
		AuditEntry entry = AuditEntry.after(null, submitted(), NOW);
		assertThat(entry.expectedHash()).isEqualTo(entry.hash());

		// what someone who turned the triggers off could do to the row: the entry is read with details it never had
		ReflectionTestUtils.setField(entry, "details", "[[\"Alıcı\",\"1.200.000\"]]");

		assertThat(entry.expectedHash()).isNotEqualTo(entry.hash());
		// a title that is missing is null
		assertThat(entry.canonical()).endsWith("\"" + AuditEntry.GENESIS + "\",null,[[\"Alıcı\",\"1.200.000\"]]]");
	}

	@Test
	void anAdminChangeHashesItsTargetAndChanges() {
		AuditEntry entry = AuditEntry.after(null, adminChange(USER_CHANGED, AYSE, AYSE_CHANGES), NOW);

		// no request, so its slot is null; the target is the subject and its name the title, and the changes follow
		// the title and the details, which an admin change does not have
		assertThat(entry.canonical()).isEqualTo("[1,\"admin/5d1c3f7e-0000-4000-8000-0000000000bb\","
				+ "\"2026-11-01T10:00:00.123456Z\",\"2026-11-01T10:00:00.123456Z\",\"USER_CHANGED\",null,"
				+ "\"user\",\"5d1c3f7e-0000-4000-8000-0000000000aa\",\"00000000-0000-0000-0000-000000000099\","
				+ "null,null,null,null,null,null,false,\"" + AuditEntry.GENESIS + "\","
				+ "\"Ayşe Şahin\",null,"
				+ "[[\"email\",\"a@example.com\",\"b@example.com\"],[\"approvalLevel\",null,\"3\"]]]");
		List<?> fields = JsonMapper.shared().readValue(entry.canonical(), List.class);
		assertThat(fields).hasSize(20);
		assertThat(fields.get(5)).isNull();
		assertThat(entry.hash()).isEqualTo(HASH_OF_ADMIN_CHANGE).isEqualTo(entry.expectedHash());
	}

	@Test
	void changingAChangeBreaksTheHash() {
		AuditEntry original = AuditEntry.after(null, adminChange(USER_CHANGED, AYSE, AYSE_CHANGES), NOW);
		Change email = AYSE_CHANGES.getFirst();
		Change level = AYSE_CHANGES.getLast();

		List<String> alteredHashes = Stream.of(
				adminChange(USER_CHANGED, AYSE, List.of(new Change("email", "a@example.com", "c@example.com"), level)),
				adminChange(USER_CHANGED, AYSE, List.of(new Change("email", "c@example.com", "b@example.com"), level)),
				adminChange(USER_CHANGED, AYSE, List.of(new Change("e-mail", "a@example.com", "b@example.com"), level)),
				// a value that was not there is not an empty one
				adminChange(USER_CHANGED, AYSE, List.of(email, new Change("approvalLevel", "", "3"))),
				adminChange(USER_CHANGED, AYSE, List.of(email, new Change("approvalLevel", "3", null))),
				adminChange(USER_CHANGED, AYSE, List.of(level, email)),
				adminChange(USER_CHANGED, AYSE, List.of(email)),
				adminChange(USER_CHANGED, AYSE, List.of()),
				adminChange(USER_CHANGED, AYSE, List.of(email, level, new Change("phoneNumber", null, "+905551234567"))),
				adminChange(USER_CHANGED, new Target("user", AYSE.id(), "Ayşe Sahin"), AYSE_CHANGES),
				adminChange(USER_CHANGED, new Target("user", "5d1c3f7e-0000-4000-8000-0000000000ab", AYSE.name()),
						AYSE_CHANGES),
				adminChange(USER_CHANGED, new Target("system", AYSE.id(), AYSE.name()), AYSE_CHANGES),
				adminChange(USER_CLOSED, AYSE, AYSE_CHANGES))
			.map(fact -> AuditEntry.after(null, fact, NOW).expectedHash()).toList();

		assertThat(alteredHashes).doesNotContain(original.hash());
	}

	@Test
	void aChangeWithNoValuesHashesAnEmptyArray() {
		AuditEntry entry = AuditEntry.after(null, adminChange(PASSWORD_RESET, AYSE, List.of()), NOW);

		assertThat(entry.canonical()).endsWith("\"" + AuditEntry.GENESIS + "\",\"Ayşe Şahin\",null,[]]");
		// none is not missing: only an entry that is no admin change has no changes at all
		assertThat(entry.view("Ayşe Şahin").changes()).isEmpty();
	}

	@Test
	void anAdminChangeShowsItsChangesInTheOrderGiven() {
		AuditEntryView view = AuditEntry.after(null, adminChange(USER_CHANGED, AYSE, AYSE_CHANGES), NOW)
			.view(AYSE.name());

		assertThat(view.action()).isEqualTo(USER_CHANGED);
		assertThat(view.requestId()).isNull();
		assertThat(view.subject()).isEqualTo(SubjectRef.of("user", AYSE.id()));
		assertThat(view.actorId()).isEqualTo(ADMIN);
		assertThat(view.title()).isEqualTo("Ayşe Şahin");
		assertThat(view.details()).isNull();
		assertThat(view.changes()).containsExactlyElementsOf(AYSE_CHANGES);
	}

	@Test
	void anEntryThatIsNoAdminChangeShowsNoChanges() {
		assertThat(AuditEntry.after(null, submitted(), NOW).view(null).changes()).isNull();
		assertThat(AuditEntry.after(null, submitted(TITLE, DETAILS), NOW).view(TITLE).changes()).isNull();
		assertThat(AuditEntry.after(null, decided(null), NOW).view(TITLE).changes()).isNull();
	}

	@Test
	void changesAddedToAnEntryWithoutATitleBreakTheHash() {
		AuditEntry entry = AuditEntry.after(null, submitted(), NOW);
		assertThat(entry.expectedHash()).isEqualTo(entry.hash());

		// what someone who turned the triggers off could do to the row: the entry is read with changes it never had
		ReflectionTestUtils.setField(entry, "changes", "[[\"email\",null,\"b@example.com\"]]");

		assertThat(entry.expectedHash()).isNotEqualTo(entry.hash());
		// a title and details that are missing are null
		assertThat(entry.canonical())
			.endsWith("\"" + AuditEntry.GENESIS + "\",null,null,[[\"email\",null,\"b@example.com\"]]]");
	}

	@Test
	void changesTakenFromAnAdminChangeBreakTheHash() {
		AuditEntry entry = AuditEntry.after(null, adminChange(USER_CHANGED, AYSE, AYSE_CHANGES), NOW);
		assertThat(entry.expectedHash()).isEqualTo(entry.hash());

		ReflectionTestUtils.setField(entry, "changes", null);

		assertThat(entry.expectedHash()).isNotEqualTo(entry.hash());
	}

	@Test
	void eachAdminChangeGetsAKeyOfItsOwn() {
		AdminChange change = new AdminChange(ADMIN, USER_CHANGED, AYSE, AYSE_CHANGES, NOW);

		AuditFact first = AuditFact.adminChange(change);
		AuditFact second = AuditFact.adminChange(change);

		assertThat(first.eventKey()).matches("admin/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
			.isNotEqualTo(second.eventKey());
		assertThat(first.requestId()).isNull();
		assertThat(first.details()).isNull();
	}

	@Test
	void anAdminChangeWithoutItsAdminOrItsChangesIsRefused() {
		// a missing admin would read as the engine acting on its own
		assertThatThrownBy(() -> new AdminChange(null, USER_CHANGED, AYSE, AYSE_CHANGES, NOW))
			.isInstanceOf(NullPointerException.class).hasMessageContaining("actorId");
		assertThatThrownBy(() -> new AdminChange(ADMIN, USER_CHANGED, AYSE, null, NOW))
			.isInstanceOf(NullPointerException.class).hasMessageContaining("changes");
	}

	@Test
	void anAdminChangeKeepsTheChangesItWasGiven() {
		List<Change> given = new ArrayList<>(AYSE_CHANGES);
		AdminChange change = new AdminChange(ADMIN, USER_CHANGED, AYSE, given, NOW);

		given.clear();

		assertThat(change.changes()).isEqualTo(AYSE_CHANGES);
	}

	/** SHA-256 of the canonical form above, computed outside this code base. */
	static final String HASH_OF_SUBMITTED = "b51942199e6e08d33bdbd56fce300d4ee82388be0765d4b8cb3a41cc1363072b";

	/** SHA-256 of the canonical form of the submission with a title and details, computed outside this code base. */
	static final String HASH_OF_TITLED_SUBMISSION = "f8582f3158c0e4d316ce2b72c2a3ba0b05adb5dbb6e97dcc16ddd83f140da0d1";

	/** SHA-256 of the canonical form of the admin change above, computed outside this code base. */
	static final String HASH_OF_ADMIN_CHANGE = "41000b27577e9c7a2a598da4fe1dcac77d2f8c5937e25138b222ec9ddf72c609";
}

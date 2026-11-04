package io.github.dmlpyunus.approvalsystem.audit;

import io.github.dmlpyunus.approvalsystem.approval.Decision.Verdict;
import io.github.dmlpyunus.approvalsystem.approval.Detail;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.Immutable;
import org.springframework.data.domain.Persistable;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * One entry of the audit trail. It is never changed: it stores the hash of the entry before it, so changing,
 * removing or reordering any entry breaks the chain from there on.
 * <p>
 * The hash is the SHA-256, in lower-case hex, of {@link #canonical()}: every field as a JSON array, in the order
 * seq, eventKey, occurredAt, recordedAt, action, requestId, subjectType, subjectId, actorId, level,
 * requiredApprovals, eligibleApprovers, deadline, verdict, reason, bypass, previousHash. Strings are quoted and
 * escaped, times are ISO-8601 instants kept to the microsecond like the database, numbers and booleans are bare,
 * and missing values are null. Anyone holding the rows can recompute it.
 * <p>
 * An entry that has a title or details, either of them, adds two values after previousHash: the title, and the details
 * as a JSON array of {@code [label, value]} pairs, quoted and escaped the same way and hashed exactly as the entry
 * stores them. A value the entry lacks is null, so details on an entry without a title are hashed too and cannot be
 * added unnoticed. A submission recorded with a title has both, with {@code []} when it has no details.
 * <p>
 * An entry that has changes, which is an admin change, adds one more value after those two: the changes as a JSON array
 * of {@code [field, before, after]} triples, in the order given, quoted and escaped the same way, with null for a value
 * that was not there, and hashed exactly as the entry stores them. It adds the title and the details as well, null
 * where it lacks them, so changes on an entry without either are hashed too and cannot be added unnoticed. An admin
 * change concerns no request: its requestId is null, its subject is what was changed, its title is the name of that
 * and it has no details, so its form ends with {@code previousHash, title, null, changes}, and {@code []} when it has
 * no changes.
 * <p>
 * An entry with none of the three, that is any other entry and any submission recorded before titles existed, adds
 * nothing, so the entries written before keep the hash they were given.
 */
@Entity
@Table(name = "audit_entry")
@Immutable
class AuditEntry implements Persistable<Long> {

	/** What the first entry stores as the hash before it. */
	static final String GENESIS = "0".repeat(64);

	@Id
	private Long seq;

	private String eventKey;

	private Instant occurredAt;

	private Instant recordedAt;

	@Enumerated(EnumType.STRING)
	private AuditAction action;

	private UUID requestId;

	private String subjectType;

	private String subjectId;

	private UUID actorId;

	private Integer level;

	private Integer requiredApprovals;

	private Integer eligibleApprovers;

	private Instant deadline;

	@Enumerated(EnumType.STRING)
	private Verdict verdict;

	private String reason;

	private boolean bypass;

	private String previousHash;

	private String title;

	/** The details as {@link #canonical()} hashes them: a JSON array of {@code [label, value]} pairs. */
	private String details;

	/** The changes as {@link #canonical()} hashes them: a JSON array of {@code [field, before, after]} triples. */
	private String changes;

	private String hash;

	@Transient
	private boolean added;

	protected AuditEntry() {
		// for JPA
	}

	private AuditEntry(long seq, AuditFact fact, Instant recordedAt, String previousHash) {
		this.seq = seq;
		this.eventKey = fact.eventKey();
		this.occurredAt = micros(fact.occurredAt());
		this.recordedAt = micros(recordedAt);
		this.action = fact.action();
		this.requestId = fact.requestId();
		this.subjectType = fact.subject().type();
		this.subjectId = fact.subject().id();
		this.actorId = fact.actorId();
		this.level = fact.level();
		this.requiredApprovals = fact.requiredApprovals();
		this.eligibleApprovers = fact.eligibleApprovers();
		this.deadline = micros(fact.deadline());
		this.verdict = fact.verdict();
		this.reason = fact.reason();
		this.bypass = fact.bypass();
		this.previousHash = previousHash;
		this.title = fact.title();
		// a submission with a title records its details, an empty array when it has none; an admin change has the name
		// of what it changed as its title, and no details
		this.details = fact.title() == null || fact.changes() != null ? null : detailsJson(fact.details());
		this.changes = fact.changes() == null ? null : changesJson(fact.changes());
		this.hash = expectedHash();
		this.added = true;
	}

	/** The entry that records {@code fact} after {@code previous}, or the first entry when there is none. */
	static AuditEntry after(AuditEntry previous, AuditFact fact, Instant recordedAt) {
		return previous == null
				? new AuditEntry(1, fact, recordedAt, GENESIS)
				: new AuditEntry(previous.seq + 1, fact, recordedAt, previous.hash);
	}

	/** The hash of the fields as they are now. It differs from {@link #hash()} if someone changed them. */
	String expectedHash() {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical().getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("Every Java runtime has SHA-256", e);
		}
	}

	String canonical() {
		List<Object> fields = new ArrayList<>(Arrays.asList(seq, eventKey, occurredAt, recordedAt, action, requestId,
				subjectType, subjectId, actorId, level, requiredApprovals, eligibleApprovers, deadline, verdict, reason,
				bypass, previousHash));
		if (title != null || details != null || changes != null) {
			fields.add(title);
			fields.add(details == null ? null : new Json(details));
			if (changes != null) {
				fields.add(new Json(changes));
			}
		}
		return jsonArray(fields.toArray());
	}

	/**
	 * The entry as an admin reads it, under {@code title}: the one its request was submitted with, which only the
	 * submission holds, or the entry's own when it concerns no request.
	 */
	AuditEntryView view(String title) {
		return new AuditEntryView(seq, occurredAt, recordedAt, action, requestId, SubjectRef.of(subjectType, subjectId),
				actorId, level, requiredApprovals, eligibleApprovers, deadline, verdict, reason, bypass, previousHash,
				hash, title, readDetails(), readChanges());
	}

	long seq() {
		return seq;
	}

	UUID requestId() {
		return requestId;
	}

	/**
	 * The title the entry was recorded with: on a submission, the one its request was submitted with, and not on those
	 * from before titles; on an admin change, the name of what it changed; on any other entry, none.
	 */
	String title() {
		return title;
	}

	String previousHash() {
		return previousHash;
	}

	String hash() {
		return hash;
	}

	@Override
	public Long getId() {
		return seq;
	}

	@Override
	public boolean isNew() {
		return added;
	}

	private static Instant micros(Instant time) {
		return time == null ? null : time.truncatedTo(ChronoUnit.MICROS);
	}

	/** The details as the JSON array of {@code [label, value]} pairs that the canonical form carries. */
	private static String detailsJson(List<Detail> details) {
		return (details == null ? List.<Detail>of() : details).stream()
			.map(detail -> jsonArray(detail.label(), detail.value()))
			.collect(Collectors.joining(",", "[", "]"));
	}

	/** The changes as the JSON array of {@code [field, before, after]} triples that the canonical form carries. */
	private static String changesJson(List<Change> changes) {
		return changes.stream()
			.map(change -> jsonArray(change.field(), change.before(), change.after()))
			.collect(Collectors.joining(",", "[", "]"));
	}

	private List<Detail> readDetails() {
		if (details == null) {
			return null;
		}
		return Arrays.stream(JsonMapper.shared().readValue(details, String[][].class))
			.map(pair -> new Detail(pair[0], pair[1])).toList();
	}

	private List<Change> readChanges() {
		if (changes == null) {
			return null;
		}
		return Arrays.stream(JsonMapper.shared().readValue(changes, String[][].class))
			.map(triple -> new Change(triple[0], triple[1], triple[2])).toList();
	}

	private static String jsonArray(Object... values) {
		StringBuilder json = new StringBuilder("[");
		for (int i = 0; i < values.length; i++) {
			if (i > 0) {
				json.append(',');
			}
			switch (values[i]) {
				case null -> json.append("null");
				case Number number -> json.append(number);
				case Boolean bool -> json.append(bool);
				case Json written -> json.append(written.text());
				case Object other -> quote(other.toString(), json);
			}
		}
		return json.append(']').toString();
	}

	private static void quote(String text, StringBuilder json) {
		json.append('"');
		for (char c : text.toCharArray()) {
			switch (c) {
				case '"' -> json.append("\\\"");
				case '\\' -> json.append("\\\\");
				default -> {
					if (c < 0x20) {
						json.append("\\u%04x".formatted((int) c));
					}
					else {
						json.append(c);
					}
				}
			}
		}
		json.append('"');
	}

	/** JSON that is already written: {@link #jsonArray} puts it in as it is, where it quotes any other text. */
	private record Json(String text) {
	}
}

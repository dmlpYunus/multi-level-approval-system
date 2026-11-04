package io.github.dmlpyunus.approvalsystem.audit;

import io.github.dmlpyunus.approvalsystem.audit.AuditEvents.EntryAppended;
import jakarta.persistence.EntityManager;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Appends to the trail one entry at a time, lists it, and checks that the chain is intact. */
@Service
@Transactional(readOnly = true)
public class AuditTrail {

	/** Serialises appends across every instance of the application, so no two entries follow the same one. */
	private static final long APPEND_LOCK = 0x4155_4449_5400L;

	private static final int CHECK_BATCH = 500;

	private final AuditEntryRepository entries;
	private final JdbcTemplate jdbc;
	private final EntityManager entityManager;
	private final ApplicationEventPublisher publisher;
	private final Clock clock;

	AuditTrail(AuditEntryRepository entries, JdbcTemplate jdbc, EntityManager entityManager,
			ApplicationEventPublisher publisher, Clock clock) {
		this.entries = entries;
		this.jdbc = jdbc;
		this.entityManager = entityManager;
		this.publisher = publisher;
		this.clock = clock;
	}

	/**
	 * Records {@code fact} at the end of the chain, in the caller's transaction. The lock is held until it commits,
	 * so the chain follows the order in which transactions commit.
	 */
	@Transactional
	void append(AuditFact fact) {
		jdbc.query("SELECT pg_advisory_xact_lock(?)", rs -> null, APPEND_LOCK);
		AuditEntry entry = AuditEntry.after(entries.findFirstByOrderBySeqDesc().orElse(null), fact, clock.instant());
		entries.save(entry);
		publisher.publishEvent(new EntryAppended(entry.seq(), fact.requestId()));
	}

	/** Up to {@code limit} entries before {@code before}, the latest first; from the end of the chain when null. */
	public List<AuditEntryView> latest(Long before, int limit) {
		return views(entries.findBySeqLessThanOrderBySeqDesc(before == null ? Long.MAX_VALUE : before,
				Limit.of(limit)));
	}

	/** Every entry about one request, the earliest first. */
	public List<AuditEntryView> ofRequest(UUID requestId) {
		return views(entries.findByRequestIdOrderBySeq(requestId));
	}

	/**
	 * Each entry of {@code page} with the title its request was submitted with, which only the submission holds, or
	 * with its own title when it concerns no request.
	 */
	private List<AuditEntryView> views(List<AuditEntry> page) {
		Set<UUID> requests = page.stream().map(AuditEntry::requestId).filter(Objects::nonNull)
			.collect(Collectors.toSet());
		Map<UUID, String> titles = new HashMap<>();
		entries.findByActionAndRequestIdIn(AuditAction.SUBMITTED, requests)
			.forEach(submission -> titles.put(submission.requestId(), submission.title()));
		return page.stream()
			.map(entry -> entry.view(entry.requestId() == null ? entry.title() : titles.get(entry.requestId())))
			.toList();
	}

	/** Walks the chain from the first entry and recomputes every hash. */
	public ChainCheck check() {
		String previousHash = AuditEntry.GENESIS;
		long seq = 0;
		List<AuditEntry> batch;
		do {
			batch = entries.findBySeqGreaterThanOrderBySeq(seq, Limit.of(CHECK_BATCH));
			for (AuditEntry entry : batch) {
				boolean intact = entry.seq() == seq + 1 && entry.previousHash().equals(previousHash)
						&& entry.hash().equals(entry.expectedHash());
				if (!intact) {
					return new ChainCheck(false, seq, previousHash, seq + 1, clock.instant());
				}
				seq = entry.seq();
				previousHash = entry.hash();
				// only read: let it go, so memory stays flat however long the chain grows
				entityManager.detach(entry);
			}
		}
		while (batch.size() == CHECK_BATCH);
		return new ChainCheck(true, seq, seq == 0 ? null : previousHash, null, clock.instant());
	}
}

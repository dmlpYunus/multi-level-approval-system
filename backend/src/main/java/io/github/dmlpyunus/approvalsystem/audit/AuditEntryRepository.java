package io.github.dmlpyunus.approvalsystem.audit;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface AuditEntryRepository extends JpaRepository<AuditEntry, Long> {

	Optional<AuditEntry> findFirstByOrderBySeqDesc();

	List<AuditEntry> findBySeqLessThanOrderBySeqDesc(long seq, Limit limit);

	List<AuditEntry> findBySeqGreaterThanOrderBySeq(long seq, Limit limit);

	List<AuditEntry> findByRequestIdOrderBySeq(UUID requestId);

	List<AuditEntry> findByActionAndRequestIdIn(AuditAction action, Collection<UUID> requestIds);
}

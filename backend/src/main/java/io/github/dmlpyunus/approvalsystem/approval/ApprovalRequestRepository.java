package io.github.dmlpyunus.approvalsystem.approval;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

interface ApprovalRequestRepository extends JpaRepository<ApprovalRequest, UUID> {

	List<ApprovalRequest> findByStatusAndDeadlineLessThanEqual(ApprovalStatus status, Instant now);

	/** The requests that may still be reminded: once the second reminder is marked, so is the first. */
	List<ApprovalRequest> findByStatusAndSecondRemindedAtIsNull(ApprovalStatus status);

	/**
	 * Writes the reminder that {@link ApprovalRequest#remindIfDue} has just marked on {@code request}, in the caller's
	 * transaction, and tells whether it did. It does not when that reminder was marked meanwhile, by another run on this
	 * instance or another, or the request is no longer pending: a reminder is made once. The mark is written on its own
	 * and leaves the version alone, so that a decision made at the same moment is not refused for it.
	 */
	default boolean markReminder(ApprovalRequest request) {
		UUID id = request.id().value();
		return request.secondRemindedAt() == null
				? markFirstReminder(id, request.firstRemindedAt()) == 1
				: markSecondReminder(id, request.secondRemindedAt()) == 1;
	}

	/** The update of {@link #markReminder} for the first reminder: 1, or 0 where it is marked or the request settled. */
	@Modifying
	@Query(value = """
			UPDATE approval_request SET first_reminded_at = :at
			WHERE id = :id AND first_reminded_at IS NULL AND status = 'PENDING_APPROVAL'""", nativeQuery = true)
	int markFirstReminder(UUID id, Instant at);

	/**
	 * The update of {@link #markReminder} for the second reminder, which marks the first as made too where it was not:
	 * 1, or 0 where it is marked or the request settled.
	 */
	@Modifying
	@Query(value = """
			UPDATE approval_request SET first_reminded_at = COALESCE(first_reminded_at, :at), second_reminded_at = :at
			WHERE id = :id AND second_reminded_at IS NULL AND status = 'PENDING_APPROVAL'""", nativeQuery = true)
	int markSecondReminder(UUID id, Instant at);

	List<ApprovalRequest> findByStatusOrderByDeadline(ApprovalStatus status);

	boolean existsBySubjectTypeAndStatus(String subjectType, ApprovalStatus status);

	List<ApprovalRequest> findByRequesterIdAndStatusOrderByDeadline(UUID requesterId, ApprovalStatus status);

	List<ApprovalRequest> findByRequesterIdAndStatusNotOrderBySubmittedAtDesc(UUID requesterId, ApprovalStatus status,
			Limit limit);

	@Query("""
			select r from ApprovalRequest r
			where r.status = io.github.dmlpyunus.approvalsystem.approval.ApprovalStatus.PENDING_APPROVAL
			  and r.deadline > :now
			  and :approver member of r.eligibleApprovers
			order by r.deadline""")
	List<ApprovalRequest> findPendingFor(UUID approver, Instant now);

	@Query("""
			select distinct r from ApprovalRequest r join r.decisions d
			where key(d) = :approver and d.decidedAt >= :since""")
	List<ApprovalRequest> findDecidedBy(UUID approver, Instant since);
}

package io.github.dmlpyunus.approvalsystem.approval;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

interface ApprovalRequestRepository extends JpaRepository<ApprovalRequest, UUID> {

	List<ApprovalRequest> findByStatusAndDeadlineLessThanEqual(ApprovalStatus status, Instant now);

	List<ApprovalRequest> findByStatusOrderByDeadline(ApprovalStatus status);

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

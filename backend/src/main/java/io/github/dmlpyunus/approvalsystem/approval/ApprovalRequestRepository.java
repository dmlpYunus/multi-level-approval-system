package io.github.dmlpyunus.approvalsystem.approval;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

interface ApprovalRequestRepository extends JpaRepository<ApprovalRequest, UUID> {

	List<ApprovalRequest> findByStatusAndDeadlineLessThanEqual(ApprovalStatus status, Instant now);
}

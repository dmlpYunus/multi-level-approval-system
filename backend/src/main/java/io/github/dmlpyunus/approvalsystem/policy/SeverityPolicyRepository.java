package io.github.dmlpyunus.approvalsystem.policy;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

interface SeverityPolicyRepository extends JpaRepository<SeverityPolicy, Integer> {

	/**
	 * The policy of a level, locked until the end of the transaction. Whoever changes a level reads it this way, so
	 * changes of the same level run one after the other, and each one reads what the one before made.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<SeverityPolicy> findForUpdateByLevel(int level);
}

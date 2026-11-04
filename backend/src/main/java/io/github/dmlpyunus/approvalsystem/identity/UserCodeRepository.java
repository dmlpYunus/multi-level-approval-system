package io.github.dmlpyunus.approvalsystem.identity;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.Repository;

import java.util.Optional;
import java.util.UUID;

interface UserCodeRepository extends Repository<UserCode, UUID> {

	/** Saves a code, or replaces the one the person has. */
	UserCode save(UserCode code);

	Optional<UserCode> findById(UUID userId);

	/**
	 * The code of a person, locked until the end of the transaction. Whoever checks a code reads it this way, so two
	 * attempts at the same moment are checked one after the other, and the second sees what the first made of the
	 * code: a code is accepted once, and no wrong attempt escapes the count.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<UserCode> findForUpdateByUserId(UUID userId);

	/** Whether the person has a linked code. A setup that waits for its first code is not one. */
	boolean existsByUserIdAndLinkedAtIsNotNull(UUID userId);

	/** Removes the code of a person. Nothing happens when there is none. */
	void deleteById(UUID userId);
}

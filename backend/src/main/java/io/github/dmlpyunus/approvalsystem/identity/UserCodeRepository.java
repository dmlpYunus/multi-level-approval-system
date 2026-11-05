package io.github.dmlpyunus.approvalsystem.identity;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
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

	/**
	 * Saves a setup that waits for its first code, unless the person has a row already, and tells whether it did: 1, or 0
	 * where the row was there. Two first setups at the same moment both find none, and the database lets one of the
	 * inserts through: the other waits for it and then does nothing, instead of failing on the primary key.
	 */
	@Modifying
	@Query(value = "INSERT INTO user_code (user_id, secret) VALUES (:userId, :secret) ON CONFLICT (user_id) DO NOTHING",
			nativeQuery = true)
	int insertWaiting(UUID userId, String secret);

	/** Whether the person has a linked code. A setup that waits for its first code is not one. */
	boolean existsByUserIdAndLinkedAtIsNotNull(UUID userId);

	/** Everyone who has a linked code. A setup that waits for its first code is not one. */
	@Query("select c.userId from UserCode c where c.linkedAt is not null")
	List<UUID> findLinkedUserIds();

	/** Removes the code of a person. Nothing happens when there is none. */
	void deleteById(UUID userId);
}

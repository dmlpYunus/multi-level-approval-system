package io.github.dmlpyunus.approvalsystem.integration;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ConnectedSystemRepository extends Repository<ConnectedSystem, UUID> {

	/** Saves a system and writes it to the database at once, so that a code that is taken is found out here. */
	ConnectedSystem saveAndFlush(ConnectedSystem system);

	List<ConnectedSystem> findAll();

	/** Every system, closed ones too. The code is unique, so the order is the same on every call. */
	List<ConnectedSystem> findAllByOrderByNameAscCodeAsc();

	boolean existsById(UUID id);

	boolean existsByCode(String code);

	/**
	 * A system, locked until the end of the transaction. Whoever changes a system reads it this way, so changes of the
	 * same system run one after the other, and each one reads what the one before made. Read a system this way before
	 * anything else reads it in the transaction: a system that was read already is not read again.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<ConnectedSystem> findForUpdateById(UUID id);

	Optional<ConnectedSystem> findByCode(String code);

	Optional<ConnectedSystem> findByKeyHash(String keyHash);
}

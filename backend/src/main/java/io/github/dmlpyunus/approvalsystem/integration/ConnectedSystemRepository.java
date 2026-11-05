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

	Optional<ConnectedSystem> findById(UUID id);

	boolean existsByCode(String code);

	/**
	 * A system, locked until the end of the transaction. Whoever changes a system reads it this way, so changes of the
	 * same system run one after the other, and each one reads what the one before made. Read a system this way before
	 * anything else reads it in the transaction: a system that was read already is not read again.
	 * <p>
	 * The lock is {@code FOR NO KEY UPDATE}, which is what Hibernate asks PostgreSQL for with a write lock, and it
	 * matters that it is no stronger. A system that files a request takes the audit trail's lock first, in the engine,
	 * and then inserts the request, whose foreign key takes a share of the system's row; an admin takes the row first
	 * and the trail last. A lock that kept that share out ({@code FOR UPDATE}) would leave the system waiting for the
	 * admin with the trail's lock in hand, and the admin waiting for the trail: each for the other. This one leaves the
	 * share alone, and {@code SystemAdministrationTests} holds an admin on the row to show it.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<ConnectedSystem> findForUpdateById(UUID id);

	Optional<ConnectedSystem> findByCode(String code);

	Optional<ConnectedSystem> findByKeyHash(String keyHash);
}

package io.github.dmlpyunus.approvalsystem.integration;

import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface ConnectedSystemRepository extends Repository<ConnectedSystem, UUID> {

	ConnectedSystem save(ConnectedSystem system);

	/** Every system, closed ones too. The code is unique, so the order is the same on every call. */
	List<ConnectedSystem> findAllByOrderByNameAscCodeAsc();

	boolean existsById(UUID id);

	boolean existsByCode(String code);

	Optional<ConnectedSystem> findById(UUID id);

	Optional<ConnectedSystem> findByCode(String code);

	Optional<ConnectedSystem> findByKeyHash(String keyHash);
}

package io.github.dmlpyunus.approvalsystem.integration;

import org.springframework.data.repository.Repository;

import java.util.Optional;
import java.util.UUID;

interface ConnectedSystemRepository extends Repository<ConnectedSystem, UUID> {

	ConnectedSystem save(ConnectedSystem system);

	boolean existsById(UUID id);

	boolean existsByCode(String code);

	Optional<ConnectedSystem> findById(UUID id);

	Optional<ConnectedSystem> findByCode(String code);

	Optional<ConnectedSystem> findByKeyHash(String keyHash);
}

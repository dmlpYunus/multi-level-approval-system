package io.github.dmlpyunus.approvalsystem.identity;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface AppUserRepository extends Repository<AppUser, UUID> {

	AppUser save(AppUser user);

	boolean existsById(UUID id);

	Optional<AppUser> findById(UUID id);

	List<AppUser> findAll();

	Optional<AppUser> findByUsername(String username);

	@Query("select u.id from AppUser u where u.active and u.approvalLevel >= :level")
	List<UUID> findActiveApproverIdsAtOrAbove(int level);
}

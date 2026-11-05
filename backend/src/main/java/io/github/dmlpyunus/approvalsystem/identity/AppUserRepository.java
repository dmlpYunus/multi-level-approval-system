package io.github.dmlpyunus.approvalsystem.identity;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface AppUserRepository extends Repository<AppUser, UUID> {

	AppUser save(AppUser user);

	boolean existsById(UUID id);

	Optional<AppUser> findById(UUID id);

	List<AppUser> findAll();

	Optional<AppUser> findByUsername(String username);

	/** Whether there is an active user with the role. */
	boolean existsByRoleAndActiveTrue(Role role);

	/** How many users there are, active or not. */
	long count();

	/** Whether the database holds any of these users, active or not. */
	boolean existsByIdIn(Collection<UUID> ids);

	/** The active approvers at or above a level who have linked a one-time code. */
	@Query("""
			select u.id from AppUser u
			where u.active and u.approvalLevel >= :level
			  and exists (select 1 from UserCode c where c.userId = u.id and c.linkedAt is not null)""")
	List<UUID> findActiveApproverIdsWithLinkedCodeAtOrAbove(int level);
}

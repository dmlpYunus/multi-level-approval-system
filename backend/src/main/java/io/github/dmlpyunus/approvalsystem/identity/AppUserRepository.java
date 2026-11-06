package io.github.dmlpyunus.approvalsystem.identity;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface AppUserRepository extends Repository<AppUser, UUID> {

	AppUser save(AppUser user);

	/** Saves a user and writes them to the database at once, so that a username that is taken is found out here. */
	AppUser saveAndFlush(AppUser user);

	boolean existsById(UUID id);

	boolean existsByUsername(String username);

	Optional<AppUser> findById(UUID id);

	/**
	 * A user, locked until the end of the transaction. Whoever changes a user reads them this way, so changes of the
	 * same user run one after the other, and each one reads what the one before made. Read a user this way before
	 * anything else reads them in the transaction: a user that was read already is not read again.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<AppUser> findForUpdateById(UUID id);

	/**
	 * The active users with a role, locked until the end of the transaction, in the order of their ids. Whoever counts
	 * the admins to keep the last one reads them this way: the count is taken after the lock, so admins who close each
	 * other at the same moment take turns. Every reader takes the locks in the same order, so none waits for another
	 * that waits for it.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	List<AppUser> findForUpdateByRoleAndActiveTrueOrderById(Role role);

	/**
	 * The active users with a role, in the order of their ids, read without a lock. Whoever only tells the admins of
	 * something reads them this way: the lock above is for whoever counts them to keep the last one.
	 */
	List<AppUser> findByRoleAndActiveTrueOrderById(Role role);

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

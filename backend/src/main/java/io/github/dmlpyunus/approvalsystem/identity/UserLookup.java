package io.github.dmlpyunus.approvalsystem.identity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Finds users for other modules and for staff screens. */
public interface UserLookup {

	Optional<UserSummary> find(UUID id);

	/** The user who logs in with this username, if they are active. Users of any role are found. */
	Optional<UserSummary> activeByUsername(String username);

	/** Every user, by display name. */
	List<UserSummary> all();
}

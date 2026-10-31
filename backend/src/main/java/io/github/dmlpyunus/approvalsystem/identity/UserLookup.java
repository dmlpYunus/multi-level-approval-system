package io.github.dmlpyunus.approvalsystem.identity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Finds users for other modules and for staff screens. */
public interface UserLookup {

	Optional<UserSummary> find(UUID id);

	/** Every user, by display name. */
	List<UserSummary> all();
}

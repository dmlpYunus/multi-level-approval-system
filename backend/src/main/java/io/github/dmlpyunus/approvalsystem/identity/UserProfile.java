package io.github.dmlpyunus.approvalsystem.identity;

import java.util.UUID;

/** Who is logged in. {@code approvalLevel} is null for everyone but approvers. */
public record UserProfile(UUID id, String username, String displayName, Role role, Integer approvalLevel) {

	static UserProfile of(AppUser user) {
		return new UserProfile(user.id().value(), user.username(), user.displayName(), user.role(),
				user.approvalLevel());
	}
}

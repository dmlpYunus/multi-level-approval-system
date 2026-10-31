package io.github.dmlpyunus.approvalsystem.identity;

import java.time.Instant;
import java.util.UUID;

/** A user as staff see them in lists and next to a request. {@code approvalLevel} is null for non-approvers. */
public record UserSummary(UUID id, String username, String displayName, Role role, Integer approvalLevel,
		Instant memberSince) {

	static UserSummary of(AppUser user) {
		return new UserSummary(user.id().value(), user.username(), user.displayName(), user.role(),
				user.approvalLevel(), user.memberSince());
	}
}

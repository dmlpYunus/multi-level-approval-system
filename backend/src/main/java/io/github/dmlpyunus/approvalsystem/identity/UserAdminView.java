package io.github.dmlpyunus.approvalsystem.identity;

import java.util.UUID;

/**
 * A user as an admin sees them, closed or not. {@code approvalLevel} is null for everyone but approvers. A person is
 * {@code ready} when they have no password left to choose and, if they are an approver or an admin, a phone linked:
 * until then they are in their first login. Nothing secret is in it.
 */
record UserAdminView(UUID id, String username, String displayName, String email, String phoneNumber, Role role,
		Integer approvalLevel, boolean active, boolean ready) {

	/** @param linked whether the user has a linked code */
	static UserAdminView of(AppUser user, boolean linked) {
		boolean ready = !user.passwordChangeRequired() && (!user.givesCodes() || linked);
		return new UserAdminView(user.id().value(), user.username(), user.displayName(), user.email(),
				user.phoneNumber(), user.role(), user.approvalLevel(), user.active(), ready);
	}
}

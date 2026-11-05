package io.github.dmlpyunus.approvalsystem.identity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * A user for an admin to add, with the limits of {@link UserRules}. The role is given once and never changes, and the
 * level is given for an approver and for nobody else: that is checked against the levels there are, which a body cannot
 * say, when the user is added.
 */
record NewUser(
		@NotBlank @Size(max = UserRules.NAME_MAX) @Pattern(regexp = UserRules.NO_NUL) String displayName,
		@NotBlank @Pattern(regexp = UserRules.USERNAME) String username,
		@NotBlank @Size(max = UserRules.EMAIL_MAX) @Pattern(regexp = UserRules.EMAIL) String email,
		@NotBlank @Pattern(regexp = UserRules.PHONE) String phoneNumber,
		@NotNull Role role,
		Integer approvalLevel) {
}

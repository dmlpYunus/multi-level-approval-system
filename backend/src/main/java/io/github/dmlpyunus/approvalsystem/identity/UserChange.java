package io.github.dmlpyunus.approvalsystem.identity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * What an admin changes of a user: the name, the e-mail address, the phone number and, for an approver, the level, with
 * the limits of {@link UserRules}. The username and the role never change, so a body has no place for them, and what a
 * body says of them is not read. The level is given for an approver, who always has one, and for nobody else.
 */
record UserChange(
		@NotBlank @Size(max = UserRules.NAME_MAX) @Pattern(regexp = UserRules.NO_NUL) String displayName,
		@NotBlank @Size(max = UserRules.EMAIL_MAX) @Pattern(regexp = UserRules.EMAIL) String email,
		@NotBlank @Pattern(regexp = UserRules.PHONE) String phoneNumber,
		Integer approvalLevel) {
}

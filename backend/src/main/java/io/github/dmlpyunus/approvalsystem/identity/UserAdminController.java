package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.approval.CodeVerifier;
import io.github.dmlpyunus.approvalsystem.identity.UserAdministration.AddedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Everything here is for admins. */
@Tag(name = "User administration", description = "Admins add, change, close and reopen users, and without the demo "
		+ "data reset a person's password or code. A refusal is a 409 whose problem detail names its reason: "
		+ "USERNAME_TAKEN, OWN_ACCOUNT, LAST_ADMIN, NO_PHONE_FOR_ROLE, or DEMO_DATA, for an account of the demo itself "
		+ "and for a reset with the demo data on. Adding an approver or an admin, opening the closed account of one "
		+ "again, and both resets ask for the admin's one-time code in the X-One-Time-Code header: a code that is not "
		+ "accepted is a 403 or a 429 whose problem detail names it as its violation, CODE_REFUSED, CODE_USED or "
		+ "CODE_LOCKED, which says in lockedUntil when code entry opens again.")
@RestController
@RequestMapping("/api/admin/users")
@PreAuthorize("hasRole('ADMIN')")
class UserAdminController {

	private final UserAdministration administration;

	UserAdminController(UserAdministration administration) {
		this.administration = administration;
	}

	@Operation(summary = "Admin: every user, by display name",
			description = "Closed users too. Each has the details an admin keeps (name, e-mail address, phone number, "
					+ "role and, for an approver, level), active, which says whether the account is open, and ready, "
					+ "which says whether the person is through their first login: no password left to choose and, "
					+ "for an approver or an admin, a phone linked, and demo, which says whether the account is one "
					+ "of the demo itself, to stay as shipped while the demo data is on. No password or key is in it.")
	@GetMapping
	List<UserAdminView> all() {
		return administration.all();
	}

	@Operation(summary = "Admin: add a user",
			description = "The username (3 to 32 characters: lower-case letters, digits, dots, underscores and "
					+ "hyphens, the first a letter or a digit), the name (at most 80 characters), the e-mail address "
					+ "(at most 120, in ASCII), the phone number (international form, like +905551234567) and the role "
					+ "are needed (400 otherwise). An approver needs a level from 1 to the highest level that has a "
					+ "rule, and nobody else may have one (400). A username that is taken is a 409. With the demo data "
					+ "the person logs in at once with the password demo, an approver or an admin has a code that is "
					+ "ready, and oneTimePassword is null. Without it oneTimePassword is a password of 16 characters in "
					+ "four groups, for the admin to hand over: this answer is the only time it is shown, it is kept "
					+ "only as a hash, and the person replaces it with a password of their own at their first login, "
					+ "where an approver or an admin also links a phone. The change goes into the audit trail with the "
					+ "values the user began with. Adding an approver or an admin asks for the admin's code; adding a "
					+ "trader or a requester does not, and a code sent with one is not checked, so it is neither used "
					+ "up nor counted (one of more than 32 characters is a 400 all the same). "
					+ CodeVerifier.HEADER_DESCRIPTION + " A code that is accepted is used up even when the user is then "
					+ "refused: a 409 because the same username was taken at the same moment.")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	AddedUser add(@AuthenticationPrincipal Jwt caller, @Valid @RequestBody NewUser body,
			@Parameter(description = "The admin's one-time code, for an approver or an admin")
			@RequestHeader(name = CodeVerifier.HEADER, required = false)
			@Size(max = CodeVerifier.MAX_CODE_LENGTH) String code) {
		return administration.add(adminOf(caller), body, code);
	}

	@Operation(summary = "Admin: change a user",
			description = "Gives the user a new name, e-mail address, phone number and, for an approver, level, within "
					+ "the limits of adding a user (400). The username and the role never change: a body that says "
					+ "otherwise is not read for them. With the demo data on, the accounts of the demo itself stay as "
					+ "shipped (409), the people an admin adds do not. A user who is not there is not found (404). The "
					+ "change goes into the audit trail with its values before and after; saving what the user has "
					+ "already records nothing.")
	@PutMapping("/{id}")
	UserAdminView change(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller,
			@Valid @RequestBody UserChange body) {
		return administration.change(adminOf(caller), id, body);
	}

	@Operation(summary = "Admin: close a user's account",
			description = "The person can no longer log in, and every token they hold ends, at its next call. Not the "
					+ "account of the admin who asks, and not the last active admin (409), and with the demo data on "
					+ "not an account of the demo itself (409). Closing an account that is closed already changes "
					+ "nothing, and a user who is not there is not found (404). The change goes into the audit trail.")
	@PostMapping("/{id}/close")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void close(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller) {
		administration.close(adminOf(caller), id);
	}

	@Operation(summary = "Admin: open a user's account again",
			description = "The person can log in again, and a login after this counts at once. The tokens that ended "
					+ "when the account was closed stay ended. With the demo data on, the accounts of the demo itself "
					+ "stay as shipped (409). Opening an account that is open already changes nothing, and a user who "
					+ "is not there is not found (404). The change goes into the audit trail. Opening the account of "
					+ "an approver or an admin again asks for the admin's code; opening a trader's or a requester's, "
					+ "or an account that is open already, does not, and a code sent with one is not checked, so it is "
					+ "neither used up nor counted (one of more than 32 characters is a 400 all the same). "
					+ CodeVerifier.HEADER_DESCRIPTION)
	@PostMapping("/{id}/reopen")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void reopen(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller,
			@Parameter(description = "The admin's one-time code, for an approver or an admin")
			@RequestHeader(name = CodeVerifier.HEADER, required = false)
			@Size(max = CodeVerifier.MAX_CODE_LENGTH) String code) {
		administration.reopen(adminOf(caller), id, code);
	}

	@Operation(summary = "Admin: give a user a new one-time password",
			description = "Only without the demo data, where the demo people share their passwords: 409 otherwise. "
					+ "The password the person has stops logging in, every token they hold ends at its next call, and "
					+ "oneTimePassword, in this answer, is the new one: the only time it is shown, and replaced by the "
					+ "person's own at their next login, which counts at once. A user who is not there is not found "
					+ "(404). The change goes into the audit trail, without the password. "
					+ CodeVerifier.HEADER_DESCRIPTION)
	@PostMapping("/{id}/reset-password")
	ResetPassword resetPassword(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller,
			@Parameter(description = "The admin's one-time code")
			@RequestHeader(name = CodeVerifier.HEADER, required = false)
			@Size(max = CodeVerifier.MAX_CODE_LENGTH) String code) {
		return new ResetPassword(administration.resetPassword(adminOf(caller), id, code));
	}

	@Operation(summary = "Admin: take a user's linked phone away",
			description = "Only without the demo data, where the demo people share their codes: 409 otherwise. The "
					+ "person's code is removed, every token they hold ends at its next call, and they link a phone "
					+ "again at their next login; an approver is not among the approvers of a new request until they "
					+ "have. Only approvers and admins have a phone (409 otherwise), and a user who is not there is "
					+ "not found (404). The change goes into the audit trail. " + CodeVerifier.HEADER_DESCRIPTION)
	@PostMapping("/{id}/reset-code")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void resetCode(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller,
			@Parameter(description = "The admin's one-time code")
			@RequestHeader(name = CodeVerifier.HEADER, required = false)
			@Size(max = CodeVerifier.MAX_CODE_LENGTH) String code) {
		administration.resetCode(adminOf(caller), id, code);
	}

	private static UUID adminOf(Jwt caller) {
		return UUID.fromString(caller.getSubject());
	}

	/** The new one-time password of a person. Answers may end up in a log line, so it is not in {@code toString}. */
	record ResetPassword(String oneTimePassword) {

		@Override
		public String toString() {
			return "ResetPassword[]";
		}
	}
}

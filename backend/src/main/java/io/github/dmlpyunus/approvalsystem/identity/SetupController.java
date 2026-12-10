package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.approval.CodeVerifier;
import io.github.dmlpyunus.approvalsystem.identity.AccountSetup.CodeSetup;
import io.github.dmlpyunus.approvalsystem.identity.AuthController.LoginResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@Tag(name = "Account setup", description = "A person's first login: a password of their own, and a phone for one-time "
		+ "codes. A refusal names its reason in its problem detail: NO_ACCOUNT (401), WRONG_PASSWORD, CODE_REFUSED and "
		+ "CODE_USED (403), CODE_LOCKED (429, with lockedUntil, the instant code entry opens again), and DEMO_DATA, "
		+ "CODE_LINKED, CODE_NOT_FOR_ROLE and CODE_SETUP_RACE (409). Choosing a password with a one-time password whose "
		+ "time is over is refused as at a login: ONE_TIME_PASSWORD_EXPIRED (401).")
@RestController
@RequestMapping("/api/auth")
class SetupController {

	private final AccountSetup setup;

	SetupController(AccountSetup setup) {
		this.setup = setup;
	}

	@Operation(summary = "Choose a password of my own",
			description = "Replaces the password the caller has with a new one. The current password must be given "
					+ "(403 otherwise), and the new one must differ from it (400), have at least 10 characters, take "
					+ "at most 72 bytes in UTF-8, a character outside ASCII taking two to four, and hold no NUL "
					+ "character (400). Open to a token that has a password to choose, and to anyone else. Not "
					+ "available while the demo data is on: the demo people share their passwords (409). The answer "
					+ "is the same as a login's: a token, with setup naming the step that is next (CODE, for an "
					+ "approver or admin who has no phone linked), or without it, with the caller's role. The token "
					+ "the caller used so far ends with the change (401 from then on): the answer's is the one to go "
					+ "on with.")
	@PostMapping("/password")
	LoginResponse changePassword(@AuthenticationPrincipal Jwt caller, @Valid @RequestBody PasswordChange body) {
		return LoginResponse.of(setup.choosePassword(userOf(caller), body.current(), body.password()));
	}

	@Operation(summary = "Start linking my phone",
			description = "Gives the key to take into an authenticator app: key, in groups of four to type, and uri, "
					+ "the same secret as an otpauth link that a QR code can carry or the phone can open. This is "
					+ "the only time the key is shown, and each call makes a new one: it replaces a setup that was "
					+ "not confirmed. The phone is linked by /api/auth/code/confirm. A caller who has a phone "
					+ "linked already gets 409, and so does one whose role gives no codes, which is anyone but an "
					+ "approver or an admin, and one whose setup lost a race with another started at the same "
					+ "moment, whose key stands. Open to a token that has a step of the first login to take.")
	@PostMapping("/code/setup")
	CodeSetup startCodeSetup(@AuthenticationPrincipal Jwt caller) {
		return setup.startCodeSetup(userOf(caller));
	}

	@Operation(summary = "Finish linking my phone",
			description = "Links the phone with a code that the app shows for the key of /api/auth/code/setup. The "
					+ "code is checked as a decision's is, and may have spaces in it, up to 32 characters (400 "
					+ "otherwise): a code that is wrong, or a call without a setup to confirm, is a 403 with "
					+ "CODE_REFUSED, and a code that was used before a 403 with CODE_USED; after too many wrong codes "
					+ "in a row, code entry is closed for a while and the answer is 429 with CODE_LOCKED, to the right "
					+ "code too, and lockedUntil, an instant, says when it opens again. A "
					+ "caller whose role gives no codes gets 409. A caller whose credentials changed while the "
					+ "request was on its way, by a reset or a closing, gets 401. A linked phone gives the code that "
					+ "approving at some levels and every bypass ask for. The "
					+ "answer is the same as a login's: a token, with setup naming the step that is next (PASSWORD, "
					+ "if the caller still has a password to choose), or without it, with the caller's role.")
	@PostMapping("/code/confirm")
	LoginResponse confirmCode(@AuthenticationPrincipal Jwt caller, @Valid @RequestBody CodeConfirmation body) {
		return LoginResponse.of(setup.confirmCode(userOf(caller), stampOf(caller), body.code()));
	}

	private static UUID userOf(Jwt caller) {
		return UUID.fromString(caller.getSubject());
	}

	/** The stamp of the credentials the token of the caller was issued against, null if it carries none. */
	private static String stampOf(Jwt caller) {
		return caller.getClaimAsString(SecurityConfiguration.STAMP_CLAIM);
	}

	/**
	 * The password of the caller, and the one they choose in its place, which no login would refuse. The size counts
	 * characters, and no character takes less than a byte: a text of more than the bytes a hash holds is turned away
	 * here, and one of fewer characters but more bytes by {@link AccountSetup#choosePassword}. Spring MVC logs the
	 * bodies it reads at DEBUG level, so neither password is in {@code toString}.
	 */
	record PasswordChange(@NotBlank String current,
			@NotBlank @Size(min = UserRules.PASSWORD_MIN, max = UserRules.PASSWORD_MAX_BYTES)
			@Pattern(regexp = UserRules.NO_NUL) String password) {

		@Override
		public String toString() {
			return "PasswordChange[]";
		}
	}

	/**
	 * The code the caller's phone shows. It is {@code @Size(min = 1)} as well as {@code @NotBlank}: the API docs read
	 * the minimum from the first. Spring MVC logs the bodies it reads at DEBUG level, so it is not in
	 * {@code toString}.
	 */
	record CodeConfirmation(@NotBlank @Size(min = 1, max = CodeVerifier.MAX_CODE_LENGTH) String code) {

		@Override
		public String toString() {
			return "CodeConfirmation[]";
		}
	}
}

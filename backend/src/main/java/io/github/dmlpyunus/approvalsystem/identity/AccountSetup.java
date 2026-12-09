package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.approval.CodeVerdict;
import io.github.dmlpyunus.approvalsystem.audit.AccountEvent;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Target;
import io.github.dmlpyunus.approvalsystem.audit.AuditAction;
import io.github.dmlpyunus.approvalsystem.identity.SetupRefused.Reason;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/**
 * The steps of a person's first login: choosing a password of their own to replace the one-time password they were
 * given, and linking a phone, which approvers and admins do before they get their roles. Each step that is taken
 * answers with the token the person has now, issued by {@link AuthService} by the same rule as at a login, so a step
 * that is done never hands out the roles while another is still to take.
 * <p>
 * Nothing here writes a password, a key or a code into a message.
 */
@Service
class AccountSetup {

	/** What an authenticator app calls the codes of this system. */
	static final String ISSUER = "Multi-Level Approval System";

	/** What is said where the demo data takes a step away, because the demo people share their passwords and codes. */
	static final String NOT_WITH_DEMO_DATA = "Not available with the demo data.";

	/**
	 * A phone's setup, shown to the person once.
	 *
	 * @param key the secret in Base32 in groups of four, to type into an app
	 * @param uri the same secret as a link that apps open, and a QR code is made of
	 */
	record CodeSetup(String key, String uri) {

		/** Leaves the secret out: a setup may end up in a log line. */
		@Override
		public String toString() {
			return "CodeSetup[]";
		}
	}

	private final AppUserRepository users;
	private final PasswordEncoder passwords;
	private final OneTimeCodes codes;
	private final AuthService auth;
	private final ApplicationEventPublisher events;
	private final Clock clock;
	private final boolean demo;

	AccountSetup(AppUserRepository users, PasswordEncoder passwords, OneTimeCodes codes, AuthService auth,
			ApplicationEventPublisher events, Clock clock, @Value("${app.demo.enabled}") boolean demo) {
		this.users = users;
		this.passwords = passwords;
		this.codes = codes;
		this.auth = auth;
		this.events = events;
		this.clock = clock;
		this.demo = demo;
	}

	/**
	 * Gives the person the password they chose, in place of the one they have, and answers with the token they have
	 * now: for the next step, or with their roles. The moment is noted as the new stamp of the person's credentials, and
	 * a token is accepted only with exactly that stamp ({@link AppUser#acceptsStamp}), so every token issued before
	 * ends and the answer's goes on, and {@link TokensEnded} is published so that what they hold open ends with them. The
	 * choice is an entry of the audit trail, written in the same transaction; the entry never holds a password.
	 * <p>
	 * The account is locked from the moment it is read, as an admin's change of it is, so that the two take turns. A
	 * password given at the moment an admin resets it is checked against what the reset left, and refused, and does not
	 * write over the reset.
	 *
	 * @throws SetupRefused with the demo data on, where the demo people share their passwords and one visitor could
	 * lock the others out; when {@code current} is not the person's password (one that takes more bytes than a hash
	 * holds never is); or when the user can no longer log in
	 * @throws LoginRefused when the current password is a one-time one whose time is over, as at a login: a setup token
	 * from a login just before that moment does not outlast it
	 * @throws IllegalArgumentException when the new password is the current one, or takes more bytes than a hash holds
	 */
	@Transactional
	AuthService.IssuedToken choosePassword(UUID userId, String current, String password) {
		if (demo) {
			throw new SetupRefused(Reason.DEMO_DATA, NOT_WITH_DEMO_DATA);
		}
		AppUser user = ableToLogIn(users.findForUpdateById(userId));
		if (!UserRules.fitsTheHash(password)) {
			throw new IllegalArgumentException("The new password may take at most " + UserRules.PASSWORD_MAX_BYTES
					+ " bytes in UTF-8, and a character outside ASCII takes two to four.");
		}
		// a current password that is longer would be read as its first bytes alone: it is wrong, and is not checked
		if (!UserRules.fitsTheHash(current) || !passwords.matches(current, user.passwordHash())) {
			throw new SetupRefused(Reason.WRONG_PASSWORD, "The current password is wrong.");
		}
		if (user.oneTimePasswordExpiredAt(clock.instant())) {
			// a token from a login just before the expiry does not outlive it: the same refusal as the login's
			throw new LoginRefused(LoginRefused.Reason.ONE_TIME_PASSWORD_EXPIRED,
					"The one-time password has expired. Ask an admin for a new one.");
		}
		if (password.equals(current)) {
			throw new IllegalArgumentException("The new password must differ from the current one.");
		}
		user.choosePassword(passwords.encode(password), clock.instant());
		events.publishEvent(new TokensEnded(user.id().value()));
		events.publishEvent(new AccountEvent(user.id().value(), AuditAction.PASSWORD_CHANGED,
				new Target("user", user.id().value().toString(), user.displayName()), clock.instant()));
		return auth.issue(user);
	}

	/**
	 * Starts linking the person's phone, or starts again if they did not finish: a new secret each time, shown here and
	 * never again. The phone is linked by {@link #confirmCode}.
	 *
	 * @throws SetupRefused when the person's role gives no codes, so that they have no phone to link; when they have a
	 * linked code; when a setup for them was started at the same moment and got there first; or when the user can no
	 * longer log in
	 */
	@Transactional
	CodeSetup startCodeSetup(UUID userId) {
		AppUser user = loggingIn(userId);
		requireARoleThatGivesCodes(user);
		String key = codes.startSetup(user.id());
		return new CodeSetup(Base32.inGroupsOfFour(key), Totp.setupLink(ISSUER, user.username(), key));
	}

	/**
	 * Links the person's phone when {@code code} is right, and answers with the token they have now. The code is
	 * checked as a decision's is, see {@link OneTimeCodes#confirm}: a wrong one is counted and the fifth in a row
	 * closes code entry.
	 * <p>
	 * No transaction is open around the check, which has one of its own and keeps its count whatever happens here, so
	 * the step never holds two connections at once, as a decision does not.
	 * <p>
	 * The step is taken in the session of a token, and the token it answers with is for the credentials of that
	 * session: the stamp of the caller's token must still be the one the person has, before the phone is linked and
	 * again before the token is issued. An admin's reset or closing that was committed while the request was on its way
	 * ended the session, and is not undone by a token that is signed for what it left.
	 *
	 * @param stamp the stamp of the credentials that the caller's token carries, null when it carries none
	 * @throws SetupRefused when the person's role gives no codes; when the code is refused or was used, or code entry is
	 * closed; or when the user can no longer log in, or their credentials are no longer the ones the caller's token was
	 * issued against
	 */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	AuthService.IssuedToken confirmCode(UUID userId, String stamp, String code) {
		AppUser user = loggingIn(userId, stamp);
		requireARoleThatGivesCodes(user);
		CodeVerdict verdict = codes.confirm(user.id(), code);
		if (verdict == CodeVerdict.LOCKED) {
			throw new SetupRefused(Reason.CODE_LOCKED,
					"Too many wrong one-time codes in a row: code entry is closed for a while",
					codes.lockedUntil(user.id()).orElse(null));
		}
		if (verdict == CodeVerdict.USED) {
			throw new SetupRefused(Reason.CODE_USED, "The one-time code was used already: the next one is needed");
		}
		if (verdict != CodeVerdict.ACCEPTED) {
			throw new SetupRefused(Reason.CODE_REFUSED, "The one-time code was not accepted");
		}
		// read again: what the person has to do now is what is stored now, if the session is still the one it was
		return auth.issue(loggingIn(userId, stamp));
	}

	/**
	 * Approvers and admins give a code with their decisions, so they link a phone. Nobody else has one to link, and a
	 * setup token of theirs that is out of date could otherwise be answered with the token of a person with nothing
	 * left to do.
	 */
	private static void requireARoleThatGivesCodes(AppUser user) {
		if (!user.givesCodes()) {
			throw new SetupRefused(Reason.CODE_NOT_FOR_ROLE, "Only approvers and admins link a phone.");
		}
	}

	/** The user of a token, who must still be able to log in: a closed user's token is of no use to them. */
	private AppUser loggingIn(UUID userId) {
		return ableToLogIn(users.findById(userId));
	}

	/** The user of a token as {@link #loggingIn(UUID)} has them, if they have the credentials it was issued against. */
	private AppUser loggingIn(UUID userId, String stamp) {
		AppUser user = loggingIn(userId);
		if (!user.acceptsStamp(stamp)) {
			throw nobodyToLogInAs();
		}
		return user;
	}

	private static AppUser ableToLogIn(Optional<AppUser> user) {
		return user.filter(AppUser::canLogIn).orElseThrow(AccountSetup::nobodyToLogInAs);
	}

	private static SetupRefused nobodyToLogInAs() {
		return new SetupRefused(Reason.NO_ACCOUNT, "Nobody can log in as the person of this token.");
	}
}

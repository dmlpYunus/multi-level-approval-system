package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalPolicyProvider;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalRuleViolation;
import io.github.dmlpyunus.approvalsystem.approval.CodeVerifier;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Target;
import io.github.dmlpyunus.approvalsystem.audit.AuditAction;
import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.text.Collator;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * What admins do with users: add them, change them, close them and open them again, and, without the demo data, give a
 * person a new one-time password or take their phone away. Every change that is made goes to the audit trail, which
 * records it in this transaction, with the values before and after where there are some; a change that changes nothing
 * records nothing. Nothing here writes a password, a hash or a key into the trail or into a message.
 * <p>
 * Whoever changes a user reads them with a lock, so admins who change the same user take turns and the trail shows what
 * each one replaced. Closing a user locks the active admins as well, before it counts them: the system is never left
 * without one, not even when two admins close each other at the same moment.
 * <p>
 * Closing a user, and both resets, end every token the person holds, see {@link AppUser#acceptsStamp}.
 * <p>
 * Adding an approver or an admin, opening the closed account of one again, and both resets ask for the one-time code
 * of the admin who makes them: a stolen password alone does not add an approver or an admin, bring a closed one back,
 * or give a person a new password or take their phone away. Changing a user's details, an approver's level among them,
 * asks for none. These run in three steps that share no transaction, as a decision of the engine that asks for a code
 * does. First what the change can be refused for without the code is checked, so that the code is neither used up nor
 * counted for a change that is bound to fail. Then the code is checked, in the transaction of its own that the verifier
 * opens, so that a wrong attempt stays counted. Last the change is made, in a new transaction that checks again: what
 * was true at the first step may not be by then, and a code that was accepted stays used, as it does for a username
 * that another admin took in between.
 * <p>
 * While the demo data is on, the accounts of the demo itself stay as shipped: they are shared by everyone who tries the
 * demo, and one visitor could otherwise close approver5 or the admin for all the others. The people an admin adds are
 * not among them.
 */
@Service
@Transactional
class UserAdministration {

	/**
	 * What PostgreSQL calls the unique key of the username, which V4 declares with a {@code UNIQUE} on the column. The
	 * table has one more, the id's, and only this one is a username that is taken. If it gets a third,
	 * {@link #isUsernameTaken} has to be told of it: {@code UserAdministrationTests} counts them.
	 */
	private static final String USERNAME_UNIQUE_KEY = "app_user_username_key";

	/**
	 * A user that was added, and the one-time password that an admin hands over for them, or null where the demo data
	 * gives them the password of the demo. It is shown once and kept nowhere.
	 */
	record AddedUser(UserAdminView user, String oneTimePassword) {

		/** Leaves the password out: an answer may end up in a log line. */
		@Override
		public String toString() {
			return "AddedUser[user=" + user + "]";
		}
	}

	private final AppUserRepository users;
	private final OneTimeCodes codes;
	private final PasswordEncoder passwords;
	private final ApprovalPolicyProvider levels;
	private final TransactionTemplate transactions;
	private final ApplicationEventPublisher events;
	private final Clock clock;
	private final boolean demo;
	private final Duration oneTimePasswordLifetime;

	UserAdministration(AppUserRepository users, OneTimeCodes codes, PasswordEncoder passwords,
			ApprovalPolicyProvider levels, TransactionTemplate transactions, ApplicationEventPublisher events,
			Clock clock, @Value("${app.demo.enabled}") boolean demo,
			@Value("${app.one-time-password.lifetime}") Duration oneTimePasswordLifetime) {
		this.users = users;
		this.codes = codes;
		this.passwords = passwords;
		this.levels = levels;
		this.transactions = transactions;
		this.events = events;
		this.clock = clock;
		this.demo = demo;
		this.oneTimePasswordLifetime = oneTimePasswordLifetime;
	}

	/**
	 * Every user, closed or not, by display name in the order of the Turkish alphabet, where Ç, Ğ, İ, Ö, Ş and Ü sit
	 * beside C, G, I, O, S and U and not after Z; by username where the names are alike.
	 */
	@Transactional(readOnly = true)
	List<UserAdminView> all() {
		Set<UserId> linked = codes.linkedUsers();
		Collator turkish = Collator.getInstance(Locale.forLanguageTag("tr"));
		return users.findAll().stream()
			.sorted(Comparator.comparing(AppUser::displayName, turkish).thenComparing(AppUser::username))
			.map(user -> UserAdminView.of(user, linked.contains(user.id()), isDemoAccount(user.id().value())))
			.toList();
	}

	/**
	 * Adds a user on behalf of the admin {@code adminId}, as {@link #add(UUID, NewUser)} does, and for an approver or an
	 * admin only once the admin's one-time {@code code} is accepted. A trader or a requester needs none, and a code that
	 * comes with one is not looked at, so it is neither used up nor counted. The steps are the ones of the class comment.
	 * Opens transactions of its own, so call it outside one: a transaction of the caller is suspended, not joined.
	 *
	 * @throws IllegalArgumentException for an approver without a level that has a rule, and for anyone else with a level
	 * @throws UserRefused when the username is taken, also by another admin's user who is added at the same moment
	 * @throws ApprovalRuleViolation when the code is asked for and not accepted, see {@link CodeVerifier#requireAccepted}
	 */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	AddedUser add(UUID adminId, NewUser body, String code) {
		transactions.executeWithoutResult(status -> requireAddable(body));
		if (body.role().givesCodes()) {
			requireTheAdminsCode(adminId, code);
		}
		return transactions.execute(status -> add(adminId, body));
	}

	/**
	 * Adds a user on behalf of the admin {@code adminId}, in the caller's transaction where there is one, and asks for no
	 * code: the last step of {@link #add(UUID, NewUser, String)}, which an admin's call comes through. With the demo data
	 * the user has the password of the demo and logs in at once, with a code that is ready if they give codes. Without it
	 * they have a one-time password, which is in the answer and nowhere else, and a password to choose and, if they give
	 * codes, a phone to link at their first login.
	 *
	 * @throws IllegalArgumentException for an approver without a level that has a rule, and for anyone else with a level
	 * @throws UserRefused when the username is taken, also by another admin's user who is added at the same moment
	 */
	AddedUser add(UUID adminId, NewUser body) {
		requireAddable(body);
		AppUser user = AppUser.of(body.role(), body.username(), body.displayName(), body.email(), body.phoneNumber(),
				body.approvalLevel());
		Instant now = clock.instant();
		user.memberSince(now);
		String oneTimePassword = demo ? null : OneTimePassword.generate();
		user.changePassword(passwords.encode(demo ? DemoUsers.PASSWORD : oneTimePassword));
		if (!demo) {
			user.requirePasswordChange(now.plus(oneTimePasswordLifetime));
		}
		save(user);
		if (demo && user.givesCodes()) {
			codes.linkNow(user.id());
		}
		AddedUser added = new AddedUser(view(user), oneTimePassword);
		// last: the trail holds its lock until this transaction commits
		events.publishEvent(new AdminChange(adminId, AuditAction.USER_ADDED, target(user), valuesOf(user), now));
		return added;
	}

	/**
	 * Gives the user the details {@code change} asks for, on behalf of the admin {@code adminId}, and returns them as
	 * they are now. What changed goes to the audit trail; the details a user has already are no change, and record
	 * nothing. The username and the role are not among the details: they never change.
	 *
	 * @throws SetupRefused with the demo data on, for an account of the demo itself
	 * @throws UnknownUser when there is no such user
	 * @throws IllegalArgumentException for an approver without a level that has a rule, and for anyone else with a level
	 */
	UserAdminView change(UUID adminId, UUID id, UserChange change) {
		requireNotADemoAccount(id);
		AppUser user = locked(id);
		requireALevelThatFits(user.role(), change.approvalLevel());
		List<Change> changes = user.change(change.displayName(), change.email(), change.phoneNumber(),
				change.approvalLevel());
		UserAdminView changed = view(user);
		if (!changes.isEmpty()) {
			// last: the trail holds its lock until this transaction commits
			events.publishEvent(new AdminChange(adminId, AuditAction.USER_CHANGED, target(user), changes,
					clock.instant()));
		}
		return changed;
	}

	/**
	 * Closes the user's account on behalf of the admin {@code adminId}: the person cannot log in, and a session they
	 * have ends at its next call. A closed account stays closed: closing it again changes nothing and records nothing.
	 * <p>
	 * The active admins are locked before the user is, all of them, in the order of their ids, and counted after the
	 * lock. Two admins who close each other at the same moment take turns, and the second finds the first one's work:
	 * one admin left, who cannot be closed. Locking the user first would have each hold the account the other waits for.
	 *
	 * @throws SetupRefused with the demo data on, for an account of the demo itself
	 * @throws UserRefused when the user is the admin who asks, or the last active admin
	 * @throws UnknownUser when there is no such user
	 */
	void close(UUID adminId, UUID id) {
		requireNotADemoAccount(id);
		if (adminId.equals(id)) {
			throw new UserRefused(UserRefused.Reason.OWN_ACCOUNT, "An admin cannot close their own account.");
		}
		List<AppUser> activeAdmins = users.findForUpdateByRoleAndActiveTrueOrderById(Role.ADMIN);
		AppUser user = locked(id);
		if (!user.active()) {
			return;
		}
		if (user.role() == Role.ADMIN && activeAdmins.size() <= 1) {
			throw new UserRefused(UserRefused.Reason.LAST_ADMIN, "The last active admin cannot be closed.");
		}
		Instant now = clock.instant();
		user.close(now);
		events.publishEvent(new TokensEnded(user.id().value()));
		// last: the trail holds its lock until this transaction commits
		events.publishEvent(new AdminChange(adminId, AuditAction.USER_CLOSED, target(user), List.of(), now));
	}

	/**
	 * Opens the user's account again on behalf of the admin {@code adminId}, as {@link #reopen(UUID, UUID)} does, and for
	 * an approver or an admin only once the admin's one-time {@code code} is accepted. A trader or a requester needs
	 * none. An account of the demo and a user who is not there are refused first, and an account that is open already is
	 * left as it is, without the code: opening it changes nothing, so a code that comes with it is neither used up nor
	 * counted. The steps are the ones of the class comment; an account that another admin opened in between is left as
	 * it is by the last one, and a code that was accepted for it stays used. Opens transactions of its own, so call it
	 * outside one: a transaction of the caller is suspended, not joined.
	 *
	 * @throws SetupRefused with the demo data on, for an account of the demo itself
	 * @throws UnknownUser when there is no such user
	 * @throws ApprovalRuleViolation when the code is asked for and not accepted, see {@link CodeVerifier#requireAccepted}
	 */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void reopen(UUID adminId, UUID id, String code) {
		requireNotADemoAccount(id);
		AppUser user = transactions.execute(status -> existing(id));
		if (user.active()) {
			return;
		}
		if (user.givesCodes()) {
			requireTheAdminsCode(adminId, code);
		}
		transactions.executeWithoutResult(status -> reopen(adminId, id));
	}

	/**
	 * Opens the user's account again on behalf of the admin {@code adminId}, in the caller's transaction where there is
	 * one. It asks for no code: it is the last step of {@link #reopen(UUID, UUID, String)}, which an admin's call comes
	 * through. The tokens that ended when it was closed stay ended, and the person logs in again. An account that is
	 * open already stays as it is, and records nothing.
	 *
	 * @throws SetupRefused with the demo data on, for an account of the demo itself
	 * @throws UnknownUser when there is no such user
	 */
	void reopen(UUID adminId, UUID id) {
		requireNotADemoAccount(id);
		AppUser user = locked(id);
		if (user.active()) {
			return;
		}
		user.reopen();
		// last: the trail holds its lock until this transaction commits
		events.publishEvent(new AdminChange(adminId, AuditAction.USER_REOPENED, target(user), List.of(),
				clock.instant()));
	}

	/**
	 * Gives the user a new one-time password on behalf of the admin {@code adminId}, as
	 * {@link #resetPassword(UUID, UUID)} does, once the admin's one-time {@code code} is accepted. The demo data and a
	 * user who is not there are refused first, so the code is neither used up nor counted for them; the steps are the
	 * ones of the class comment. Opens transactions of its own, so call it outside one: a transaction of the caller is
	 * suspended, not joined.
	 *
	 * @throws SetupRefused with the demo data on
	 * @throws UnknownUser when there is no such user
	 * @throws ApprovalRuleViolation when the code is not accepted, see {@link CodeVerifier#requireAccepted}
	 */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	String resetPassword(UUID adminId, UUID id, String code) {
		requireRealUse();
		transactions.executeWithoutResult(status -> existing(id));
		requireTheAdminsCode(adminId, code);
		return transactions.execute(status -> resetPassword(adminId, id));
	}

	/**
	 * Gives the user a new one-time password on behalf of the admin {@code adminId}, in the caller's transaction where
	 * there is one, and returns it: this is the only time it is known. It asks for no code: it is the last step of
	 * {@link #resetPassword(UUID, UUID, String)}, which an admin's call comes through. The password the person had no
	 * longer logs in, their sessions end at their next call, and they choose a password of their own at their next
	 * login. Only without the demo data.
	 *
	 * @throws SetupRefused with the demo data on, where the demo people share their passwords and one admin could
	 * lock the others out
	 * @throws UnknownUser when there is no such user
	 */
	String resetPassword(UUID adminId, UUID id) {
		requireRealUse();
		AppUser user = locked(id);
		Instant now = clock.instant();
		String oneTimePassword = newOneTimePassword(user, now);
		endTokens(user);
		// last: the trail holds its lock until this transaction commits
		events.publishEvent(new AdminChange(adminId, AuditAction.PASSWORD_RESET, target(user), List.of(), now));
		return oneTimePassword;
	}

	/**
	 * Takes the linked phone of the user away on behalf of the admin {@code adminId}, as {@link #resetCode(UUID, UUID)}
	 * does, once the admin's one-time {@code code} is accepted. The demo data, a user who is not there and a user with
	 * no phone are refused first, so the code is neither used up nor counted for them; the steps are the ones of the
	 * class comment. Opens transactions of its own, so call it outside one: a transaction of the caller is suspended,
	 * not joined.
	 *
	 * @throws SetupRefused with the demo data on
	 * @throws UserRefused when the user's role gives no codes, so that there is no phone to take away
	 * @throws UnknownUser when there is no such user
	 * @throws ApprovalRuleViolation when the code is not accepted, see {@link CodeVerifier#requireAccepted}
	 */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void resetCode(UUID adminId, UUID id, String code) {
		requireRealUse();
		transactions.executeWithoutResult(status -> requireAPhone(existing(id)));
		requireTheAdminsCode(adminId, code);
		transactions.executeWithoutResult(status -> resetCode(adminId, id));
	}

	/**
	 * Takes the linked phone of the user away on behalf of the admin {@code adminId}, in the caller's transaction where
	 * there is one. It asks for no code: it is the last step of {@link #resetCode(UUID, UUID, String)}, which an admin's
	 * call comes through. Their sessions end at their next call, the next login asks them to link a phone again, and an
	 * approver is not among the approvers of a new request until they have. Only without the demo data.
	 *
	 * @throws SetupRefused with the demo data on, where the demo people share their codes
	 * @throws UserRefused when the user's role gives no codes, so that there is no phone to take away
	 * @throws UnknownUser when there is no such user
	 */
	void resetCode(UUID adminId, UUID id) {
		requireRealUse();
		AppUser user = locked(id);
		requireAPhone(user);
		Instant now = clock.instant();
		unlinkPhone(user, now);
		endTokens(user);
		// last: the trail holds its lock until this transaction commits
		events.publishEvent(new AdminChange(adminId, AuditAction.CODE_RESET, target(user), List.of(), now));
	}

	// The steps of the two resets, which the recovery of an admin takes as well, see AdminRecovery. Each takes a user
	// who was read with a lock in the caller's transaction, and records nothing: the caller records what it did, last.

	/**
	 * Gives the user a new one-time password, and returns it: this is the only time it is known. The password they had
	 * no longer logs in, they choose one of their own at their next login, and their credentials change at {@code at},
	 * which ends the tokens they hold, see {@link AppUser#acceptsStamp}. The password stops working after the lifetime
	 * that {@code app.one-time-password.lifetime} sets.
	 */
	String newOneTimePassword(AppUser user, Instant at) {
		String oneTimePassword = OneTimePassword.generate();
		user.resetPassword(passwords.encode(oneTimePassword), at, at.plus(oneTimePasswordLifetime));
		return oneTimePassword;
	}

	/**
	 * Takes the user's phone away, linked or waiting for its first code: their next login asks them to link one again.
	 * Their credentials change at {@code at}, which ends the tokens they hold, see {@link AppUser#acceptsStamp}.
	 */
	void unlinkPhone(AppUser user, Instant at) {
		codes.reset(user.id());
		user.resetCode(at);
	}

	/** Tells whatever holds something open with the user's tokens that they ended, see {@link TokensEnded}. */
	void endTokens(AppUser user) {
		events.publishEvent(new TokensEnded(user.id().value()));
	}

	/** The user, locked until the end of the transaction. Nothing may have read them before. */
	private AppUser locked(UUID id) {
		return users.findForUpdateById(id).orElseThrow(() -> new UnknownUser(id));
	}

	/** The user, read without a lock, for a check made before the admin's code. */
	private AppUser existing(UUID id) {
		return users.findById(id).orElseThrow(() -> new UnknownUser(id));
	}

	/** Fails unless the admin's code is accepted, see {@link CodeVerifier#requireAccepted}. */
	private void requireTheAdminsCode(UUID adminId, String code) {
		CodeVerifier.requireAccepted(codes, new UserId(adminId), code);
	}

	/** A user can be added with a level that fits their role and a username that is free. */
	private void requireAddable(NewUser body) {
		requireALevelThatFits(body.role(), body.approvalLevel());
		if (users.existsByUsername(body.username())) {
			throw usernameTaken();
		}
	}

	/** Only approvers and admins have a phone to take away. */
	private static void requireAPhone(AppUser user) {
		if (!user.givesCodes()) {
			throw new UserRefused(UserRefused.Reason.NO_PHONE_FOR_ROLE,
					"Only approvers and admins have a phone linked.");
		}
	}

	private void save(AppUser user) {
		try {
			users.saveAndFlush(user);
		}
		catch (DataIntegrityViolationException e) {
			// Two users added with the same username at the same moment both found it free, and the database lets one in
			if (isUsernameTaken(e)) {
				throw usernameTaken();
			}
			throw e;
		}
	}

	/**
	 * Whether what the database refused is a username that is taken: a unique key, and the username's. Hibernate reads
	 * the name of the key from PostgreSQL's message, in English, so a server that words it otherwise gives none; a
	 * unique key without a name is taken for the username's, the one a caller can collide on, as the id of a user an
	 * admin adds is made here. A unique key that is named, and is another's, is not a username that is taken: it stays
	 * the database's refusal.
	 */
	static boolean isUsernameTaken(DataIntegrityViolationException refusal) {
		if (refusal.getCause() instanceof ConstraintViolationException violation
				&& violation.getKind() == ConstraintKind.UNIQUE) {
			return violation.getConstraintName() == null || USERNAME_UNIQUE_KEY.equals(violation.getConstraintName());
		}
		return false;
	}

	private static UserRefused usernameTaken() {
		return new UserRefused(UserRefused.Reason.USERNAME_TAKEN, "This username is taken.");
	}

	/** The demo people share their passwords and their codes, which one admin could take from the others. */
	private void requireRealUse() {
		if (demo) {
			throw new SetupRefused(SetupRefused.Reason.DEMO_DATA, AccountSetup.NOT_WITH_DEMO_DATA);
		}
	}

	/**
	 * The accounts of the demo are shared by everyone who tries it, so they stay as shipped while the demo data is on.
	 * This is looked at before the account is read and before the change is checked, though a body that is not valid is
	 * answered 400 before it comes here.
	 */
	private void requireNotADemoAccount(UUID id) {
		if (isDemoAccount(id)) {
			throw new SetupRefused(SetupRefused.Reason.DEMO_DATA, AccountSetup.NOT_WITH_DEMO_DATA);
		}
	}

	/** Whether the account is one of the demo itself: an id of {@link DemoUsers}, while the demo data is on. */
	private boolean isDemoAccount(UUID id) {
		return demo && DemoUsers.ALL.contains(id);
	}

	/**
	 * An approver has a level from 1 to the highest level that has a rule, and nobody else has one. The levels that
	 * have a rule are the engine's to say: the policies it was given.
	 */
	private void requireALevelThatFits(Role role, Integer level) {
		if (role != Role.APPROVER) {
			if (level != null) {
				throw new IllegalArgumentException("Only approvers have a level.");
			}
			return;
		}
		if (level == null || level < 1 || !levels.defines(level)) {
			throw new IllegalArgumentException("An approver needs a level from 1 to " + highestLevel() + ".");
		}
	}

	/** The highest level that has a rule: the levels are numbered from 0, without gaps. */
	private int highestLevel() {
		int highest = 0;
		while (levels.defines(highest + 1)) {
			highest++;
		}
		return highest;
	}

	private UserAdminView view(AppUser user) {
		return UserAdminView.of(user, user.givesCodes() && codes.linked(user.id()), isDemoAccount(user.id().value()));
	}

	/** The user as the admin knows them: by name, and by the id that the trail says them by. */
	private static Target target(AppUser user) {
		return new Target("user", user.id().value().toString(), user.displayName());
	}

	/** What a user begins with, after only: a level is among it for an approver. */
	private static List<Change> valuesOf(AppUser user) {
		List<Change> values = new ArrayList<>(List.of(new Change("displayName", null, user.displayName()),
				new Change("username", null, user.username()), new Change("email", null, user.email()),
				new Change("phoneNumber", null, user.phoneNumber()), new Change("role", null, user.role().name())));
		if (user.approvalLevel() != null) {
			values.add(new Change("approvalLevel", null, user.approvalLevel().toString()));
		}
		return values;
	}
}

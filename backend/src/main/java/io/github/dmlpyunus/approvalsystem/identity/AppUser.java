package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A person who uses the system. Approvers have an approval level, everyone else has none.
 * <p>
 * An update writes the columns that changed and no others, as a second line of defence. Whoever changes an account
 * reads it with a lock first, a person's own password change included, so that two changes take turns. A copy that was
 * read before and is written later, a password change that took a moment to check the old password, still writes what
 * it changed and never what it only read, such as an account that an admin closed in between.
 */
@Entity
@Table(name = "app_user")
@DynamicUpdate
class AppUser {

	@Id
	private UUID id;

	private String username;

	private String displayName;

	private String email;

	private String phoneNumber;

	@Enumerated(EnumType.STRING)
	private Role role;

	private Integer approvalLevel;

	private boolean active;

	private String passwordHash;

	private boolean passwordChangeRequired;

	private Instant credentialsChangedAt;

	private Instant oneTimePasswordExpiresAt;

	private Instant createdAt;

	protected AppUser() {
		// for JPA
	}

	private AppUser(String username, String displayName, String email, String phoneNumber, Role role,
			Integer approvalLevel) {
		this.id = UUID.randomUUID();
		this.username = Objects.requireNonNull(username, "username");
		this.displayName = Objects.requireNonNull(displayName, "displayName");
		this.email = Objects.requireNonNull(email, "email");
		this.phoneNumber = Objects.requireNonNull(phoneNumber, "phoneNumber");
		this.role = role;
		this.approvalLevel = approvalLevel;
		this.active = true;
		this.createdAt = Instant.now();
	}

	static AppUser trader(String username, String displayName, String email, String phoneNumber) {
		return new AppUser(username, displayName, email, phoneNumber, Role.TRADER, null);
	}

	static AppUser requester(String username, String displayName, String email, String phoneNumber) {
		return new AppUser(username, displayName, email, phoneNumber, Role.REQUESTER, null);
	}

	static AppUser approver(String username, String displayName, String email, String phoneNumber, int approvalLevel) {
		if (approvalLevel < 1) {
			throw new IllegalArgumentException("An approver's level must be at least 1");
		}
		return new AppUser(username, displayName, email, phoneNumber, Role.APPROVER, approvalLevel);
	}

	static AppUser admin(String username, String displayName, String email, String phoneNumber) {
		return new AppUser(username, displayName, email, phoneNumber, Role.ADMIN, null);
	}

	/**
	 * A new user with a role. Only an approver has {@code approvalLevel}, and every approver has one.
	 *
	 * @throws IllegalArgumentException for an approver without a level, or with one below 1, and for anyone else with one
	 */
	static AppUser of(Role role, String username, String displayName, String email, String phoneNumber,
			Integer approvalLevel) {
		requireALevelForApproversOnly(role, approvalLevel);
		return switch (role) {
			case TRADER -> trader(username, displayName, email, phoneNumber);
			case REQUESTER -> requester(username, displayName, email, phoneNumber);
			case APPROVER -> approver(username, displayName, email, phoneNumber, approvalLevel);
			case ADMIN -> admin(username, displayName, email, phoneNumber);
		};
	}

	/**
	 * Only that a level is there for an approver and for nobody else: which levels there are, the account does not say.
	 */
	private static void requireALevelForApproversOnly(Role role, Integer approvalLevel) {
		if (role != Role.APPROVER && approvalLevel != null) {
			throw new IllegalArgumentException("Only approvers have a level");
		}
		if (role == Role.APPROVER && approvalLevel == null) {
			throw new IllegalArgumentException("An approver needs a level");
		}
	}

	/** Gives a new, not yet saved user a fixed id. Used for the demo users. */
	AppUser withId(UUID fixedId) {
		this.id = Objects.requireNonNull(fixedId, "fixedId");
		return this;
	}

	UserId id() {
		return new UserId(id);
	}

	void deactivate() {
		active = false;
	}

	/**
	 * An admin closes the account. The person cannot log in, and every token they hold ends, see
	 * {@link #acceptsStamp}.
	 */
	void close(Instant at) {
		deactivate();
		stampCredentials(at);
	}

	/**
	 * An admin opens the account again. The credentials keep the stamp the closing noted, so the tokens from before the
	 * closing stay ended.
	 */
	void reopen() {
		active = true;
	}

	/**
	 * Gives the user the details given, and says what changed: a {@link Change} for each of {@code displayName},
	 * {@code email}, {@code phoneNumber} and {@code approvalLevel} that is not what it was, in that order, with the
	 * values as text and null for a level that was not there. It is empty when nothing changed. The username and the
	 * role are not among them, they never change.
	 *
	 * @throws IllegalArgumentException for an approver without a level or with one below 1, and for anyone else with one
	 */
	List<Change> change(String displayName, String email, String phoneNumber, Integer approvalLevel) {
		requireALevelForApproversOnly(role, approvalLevel);
		if (approvalLevel != null && approvalLevel < 1) {
			throw new IllegalArgumentException("An approver's level must be at least 1");
		}
		List<Change> changes = new ArrayList<>();
		changed(changes, "displayName", this.displayName, Objects.requireNonNull(displayName, "displayName"));
		changed(changes, "email", this.email, Objects.requireNonNull(email, "email"));
		changed(changes, "phoneNumber", this.phoneNumber, Objects.requireNonNull(phoneNumber, "phoneNumber"));
		changed(changes, "approvalLevel", text(this.approvalLevel), text(approvalLevel));
		this.displayName = displayName;
		this.email = email;
		this.phoneNumber = phoneNumber;
		this.approvalLevel = approvalLevel;
		return changes;
	}

	/**
	 * An admin gives the person a new one-time password, to replace with their own at their next login. Every token they
	 * hold ends, see {@link #acceptsStamp}.
	 *
	 * @param encodedOneTimePassword an already encoded password, never a plain one
	 * @param expiresAt when the one-time password stops working, see {@link #oneTimePasswordExpiredAt}
	 */
	void resetPassword(String encodedOneTimePassword, Instant at, Instant expiresAt) {
		changePassword(encodedOneTimePassword);
		requirePasswordChange(expiresAt);
		stampCredentials(at);
	}

	/**
	 * An admin removed the person's linked phone, a code that is kept apart from the user, see {@link OneTimeCodes}: the
	 * next login asks them to link a phone again. Every token they hold ends, see {@link #acceptsStamp}.
	 */
	void resetCode(Instant at) {
		stampCredentials(at);
	}

	private static void changed(List<Change> changes, String field, String before, String after) {
		if (!Objects.equals(before, after)) {
			changes.add(new Change(field, before, after));
		}
	}

	private static String text(Integer level) {
		return level == null ? null : level.toString();
	}

	/** @param encodedPassword an already encoded password, never a plain one */
	void changePassword(String encodedPassword) {
		this.passwordHash = Objects.requireNonNull(encodedPassword, "encodedPassword");
	}

	/**
	 * Notes that the password the person has is a one-time one, which they replace with a password of their own at
	 * their next login. Until they do, their token has no roles, see {@link AuthService#issue}.
	 */
	void requirePasswordChange() {
		requirePasswordChange(null);
	}

	/**
	 * Notes that the password the person has is a one-time one that stops working at {@code expiresAt}: from then on a
	 * login with it is refused, and an admin gives them a new one. The first admin's, which the operator chose, has no
	 * end, see {@link #requirePasswordChange()}.
	 *
	 * @param expiresAt when the password stops working; null when it never does
	 */
	void requirePasswordChange(Instant expiresAt) {
		this.passwordChangeRequired = true;
		this.oneTimePasswordExpiresAt = expiresAt;
	}

	/**
	 * Whether the person still has a one-time password to replace, and it stopped working at or before {@code now}. A
	 * password the person chose has no end, and neither has a one-time one that has no moment noted.
	 */
	boolean oneTimePasswordExpiredAt(Instant now) {
		return passwordChangeRequired && oneTimePasswordExpiresAt != null && !now.isBefore(oneTimePasswordExpiresAt);
	}

	/**
	 * The person chooses their own password. They no longer have one to replace. Every token they hold ends, see
	 * {@link #acceptsStamp}, and the one that this change returns is issued with the stamp it notes.
	 *
	 * @param encodedPassword an already encoded password, never a plain one
	 */
	void choosePassword(String encodedPassword, Instant at) {
		changePassword(encodedPassword);
		this.passwordChangeRequired = false;
		this.oneTimePasswordExpiresAt = null;
		stampCredentials(at);
	}

	/**
	 * Notes that the credentials changed at {@code at}, as the stamp that tokens are issued with and checked against. A
	 * stamp is never one that came before, whatever the clock says, which stands still in a test and may be set back:
	 * it is {@code at}, or one microsecond after the stamp before it when {@code at} is not later than that. The
	 * database keeps microseconds, and so does the stamp, so that it is read back exactly as it is noted.
	 */
	private void stampCredentials(Instant at) {
		Instant moment = Objects.requireNonNull(at, "at").truncatedTo(ChronoUnit.MICROS);
		Instant least = credentialsChangedAt == null ? moment : credentialsChangedAt.plus(1, ChronoUnit.MICROS);
		this.credentialsChangedAt = moment.isBefore(least) ? least : moment;
	}

	/**
	 * The stamp of the person's credentials as a token carries it, or null while their credentials never changed: the
	 * moment of the last change that ended their tokens, as ISO-8601 text, which reads back as the moment it was.
	 */
	String credentialsStamp() {
		return credentialsChangedAt == null ? null : credentialsChangedAt.toString();
	}

	/**
	 * Whether a token that carries {@code stamp} was issued against the credentials the person has now: the stamp is
	 * exactly the one they have, or there is none on either side. Every change that ends tokens (the person's own
	 * password change, a closing, a reset of the password or of the code) notes a stamp that none before it had, so a
	 * token issued against the credentials as they were does not match, however late it was signed, and the one that
	 * the own password change returns, which carries the new stamp, does. Opening an account again notes none: the
	 * tokens from before it was closed stay ended.
	 *
	 * @param stamp the stamp the token carries; null for a token that carries none
	 */
	boolean acceptsStamp(String stamp) {
		if (credentialsChangedAt == null) {
			return stamp == null;
		}
		try {
			return stamp != null && credentialsChangedAt.equals(Instant.parse(stamp));
		}
		catch (DateTimeParseException e) {
			return false;
		}
	}

	boolean canLogIn() {
		return active && passwordHash != null;
	}

	/** Whether the person gives a one-time code with their decisions, and so must link a phone: approvers and admins. */
	boolean givesCodes() {
		return role == Role.APPROVER || role == Role.ADMIN;
	}

	/**
	 * Sets when the user joined: the application's clock at the time, or for the demo users a time before the database
	 * began. A new user is given a moment by whoever creates them; the one the constructor sets is for tests only.
	 */
	void memberSince(Instant since) {
		this.createdAt = Objects.requireNonNull(since, "since");
	}

	Instant memberSince() {
		return createdAt;
	}

	String passwordHash() {
		return passwordHash;
	}

	boolean passwordChangeRequired() {
		return passwordChangeRequired;
	}

	/** When the person's one-time password stops working, or null when they have none or theirs never does. */
	Instant oneTimePasswordExpiresAt() {
		return oneTimePasswordExpiresAt;
	}

	/**
	 * When the person's credentials last changed, or null if they never did. This is the stamp that their tokens carry,
	 * see {@link #credentialsStamp}.
	 */
	Instant credentialsChangedAt() {
		return credentialsChangedAt;
	}

	String username() {
		return username;
	}

	String displayName() {
		return displayName;
	}

	String email() {
		return email;
	}

	String phoneNumber() {
		return phoneNumber;
	}

	Role role() {
		return role;
	}

	Integer approvalLevel() {
		return approvalLevel;
	}

	boolean active() {
		return active;
	}
}

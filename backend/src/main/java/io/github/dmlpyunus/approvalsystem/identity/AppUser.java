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
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A person who uses the system. Approvers have an approval level, everyone else has none.
 * <p>
 * An update writes the columns that changed and no others. A person's own password change reads the row and writes it
 * back a moment later, and an admin may close the account, or change it, in between: with every column written, the
 * password change would write the account open again, with the details it had read.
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
		requireALevelThatFits(role, approvalLevel);
		return switch (role) {
			case TRADER -> trader(username, displayName, email, phoneNumber);
			case REQUESTER -> requester(username, displayName, email, phoneNumber);
			case APPROVER -> approver(username, displayName, email, phoneNumber, approvalLevel);
			case ADMIN -> admin(username, displayName, email, phoneNumber);
		};
	}

	private static void requireALevelThatFits(Role role, Integer approvalLevel) {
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
	 * An admin closes the account. The person cannot log in, and every token they hold ends, also one issued in the
	 * second of {@code at}, see {@link #endTokensOfTheSecondOf}.
	 */
	void close(Instant at) {
		deactivate();
		endTokensOfTheSecondOf(at);
	}

	/** An admin opens the account again. The tokens that stopped counting when it was closed do not count again. */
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
		requireALevelThatFits(role, approvalLevel);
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
	 * hold ends, also one issued in the second of {@code at}, see {@link #endTokensOfTheSecondOf}.
	 *
	 * @param encodedOneTimePassword an already encoded password, never a plain one
	 */
	void resetPassword(String encodedOneTimePassword, Instant at) {
		changePassword(encodedOneTimePassword);
		requirePasswordChange();
		endTokensOfTheSecondOf(at);
	}

	/**
	 * An admin removed the person's linked phone, a code that is kept apart from the user, see {@link OneTimeCodes}: the
	 * next login asks them to link a phone again. Every token they hold ends, also one issued in the second of
	 * {@code at}, see {@link #endTokensOfTheSecondOf}.
	 */
	void resetCode(Instant at) {
		endTokensOfTheSecondOf(at);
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
		this.passwordChangeRequired = true;
	}

	/**
	 * The person chooses their own password. They no longer have one to replace. {@code at} is noted as it is, as the
	 * moment their credentials changed, for telling the tokens issued before it from the ones issued after: the token
	 * that this change returns is issued in the second of {@code at}, and has to count.
	 *
	 * @param encodedPassword an already encoded password, never a plain one
	 */
	void choosePassword(String encodedPassword, Instant at) {
		changePassword(encodedPassword);
		this.passwordChangeRequired = false;
		this.credentialsChangedAt = Objects.requireNonNull(at, "at");
	}

	/**
	 * Notes that every token issued up to and within the second of {@code at} no longer counts, for a change that an
	 * admin makes. A token carries its issue time in whole seconds, so one issued in the second of the change, a moment
	 * before it, cannot be told from one issued after: the moment noted is the next whole second, where the tokens that
	 * count begin. A person who logs in within what is left of that second gets a token that has ended already, and logs
	 * in again a moment later.
	 */
	private void endTokensOfTheSecondOf(Instant at) {
		this.credentialsChangedAt = Objects.requireNonNull(at, "at").truncatedTo(ChronoUnit.SECONDS).plusSeconds(1);
	}

	/**
	 * Whether a token issued at {@code issuedAt} counts: it does unless the moment noted for the person's credentials
	 * lies after the second it was issued in. A token carries its issue time in whole seconds, so that moment is taken in
	 * whole seconds too, and a token issued in its second counts. A person's own password change notes the exact moment,
	 * so the token it returns, issued in that second, counts; an admin's change notes the next whole second, so that no
	 * token issued up to and within the second of the change does.
	 *
	 * @param issuedAt when the token was issued, in whole seconds; null for a token that does not say
	 */
	boolean acceptsTokenIssuedAt(Instant issuedAt) {
		if (credentialsChangedAt == null) {
			return true;
		}
		return issuedAt != null && !issuedAt.isBefore(credentialsChangedAt.truncatedTo(ChronoUnit.SECONDS));
	}

	boolean canLogIn() {
		return active && passwordHash != null;
	}

	/** Whether the person gives a one-time code with their decisions, and so must link a phone: approvers and admins. */
	boolean givesCodes() {
		return role == Role.APPROVER || role == Role.ADMIN;
	}

	/** Sets when the user joined. Used for the demo users, whose history starts before the database does. */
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

	/**
	 * The moment from which the tokens issued earlier no longer count, or null if the person's credentials never
	 * changed: the exact time of their own password change, or the next whole second after a change by an admin.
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

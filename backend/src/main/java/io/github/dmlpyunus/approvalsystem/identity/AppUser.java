package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.approval.UserId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** A person who uses the system. Approvers have an approval level, everyone else has none. */
@Entity
@Table(name = "app_user")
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
	 * The person chooses their own password. They no longer have one to replace. {@code at} is noted as the moment
	 * their credentials changed, for telling the tokens issued before it from the ones issued after.
	 *
	 * @param encodedPassword an already encoded password, never a plain one
	 */
	void choosePassword(String encodedPassword, Instant at) {
		changePassword(encodedPassword);
		this.passwordChangeRequired = false;
		this.credentialsChangedAt = Objects.requireNonNull(at, "at");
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

	/** When the person's credentials last changed, or null if they never did. */
	Instant credentialsChangedAt() {
		return credentialsChangedAt;
	}

	String username() {
		return username;
	}

	String displayName() {
		return displayName;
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

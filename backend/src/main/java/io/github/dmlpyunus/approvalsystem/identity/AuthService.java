package io.github.dmlpyunus.approvalsystem.identity;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Checks passwords and issues access tokens. Every token is issued by {@link #issue}, whether it answers a login or a
 * step of the first login, so one rule decides what a token opens.
 */
@Service
@Transactional(readOnly = true)
class AuthService {

	/**
	 * A token as it is issued. It leaves the token out of {@code toString}: a token may end up in a log line.
	 *
	 * @param setup the step the person has to take before they get their roles, or null when they have none: the token
	 * has their roles then
	 */
	record IssuedToken(String accessToken, Instant expiresAt, UserProfile user, Setup setup) {

		@Override
		public String toString() {
			return "IssuedToken[user=" + user + ", setup=" + setup + "]";
		}
	}

	private final AppUserRepository users;
	private final OneTimeCodes codes;
	private final PasswordEncoder passwords;
	private final JwtEncoder jwt;
	private final ApplicationEventPublisher events;
	private final Clock clock;
	private final Duration tokenLifetime;
	/** A hash of a random value, made with the real encoder, that a login for no one is checked against. */
	private final String unknownUserHash;

	AuthService(AppUserRepository users, OneTimeCodes codes, PasswordEncoder passwords, JwtEncoder jwt,
			ApplicationEventPublisher events, Clock clock,
			@Value("${app.security.token-lifetime}") Duration tokenLifetime) {
		this.users = users;
		this.codes = codes;
		this.passwords = passwords;
		this.jwt = jwt;
		this.events = events;
		this.clock = clock;
		this.tokenLifetime = tokenLifetime;
		this.unknownUserHash = passwords.encode(UUID.randomUUID().toString());
	}

	/**
	 * Returns a token when the username and password match an active user. A password that takes more bytes than a hash
	 * holds is wrong whoever it is given for: nobody may choose one, and BCrypt would read only its first bytes, so a
	 * longer one would log in as the password it starts with. It is not checked at all.
	 * <p>
	 * A username that is not there, or is closed, is checked against a hash all the same, so the time a refusal takes
	 * does not tell it from a wrong password.
	 * <p>
	 * A login that gets a token is published as {@link LoggedIn}, and one that is refused is not.
	 *
	 * @throws LoginRefused when the password is right but is a one-time password whose time is over; a wrong password is
	 * told to nobody, so it is never this
	 */
	Optional<IssuedToken> logIn(String username, String password) {
		if (!UserRules.fitsTheHash(password)) {
			return Optional.empty();
		}
		Optional<AppUser> user = users.findByUsername(username).filter(AppUser::canLogIn);
		if (user.isEmpty()) {
			passwords.matches(password, unknownUserHash);
			return Optional.empty();
		}
		Optional<AppUser> right = user.filter(found -> passwords.matches(password, found.passwordHash()));
		if (right.filter(found -> found.oneTimePasswordExpiredAt(clock.instant())).isPresent()) {
			throw new LoginRefused(LoginRefused.Reason.ONE_TIME_PASSWORD_EXPIRED,
					"The one-time password has expired. Ask an admin for a new one.");
		}
		Optional<IssuedToken> token = right.map(this::issue);
		token.ifPresent(issued -> events.publishEvent(new LoggedIn(issued.user().id(), issued.user().role())));
		return token;
	}

	Optional<UserProfile> profile(UUID userId) {
		return users.findById(userId).map(UserProfile::of);
	}

	/**
	 * The token a person gets now. A person who has a password to choose gets a setup token for that step; failing
	 * that, an approver or admin who has no phone linked gets one for linking it. Everyone else gets their role. The
	 * order is the same wherever a token is issued, so linking a phone never skips a password that is still to choose.
	 * A setup token has no roles, and the security configuration lets it call the setup steps and nothing else.
	 * <p>
	 * The token carries the stamp of the person's credentials, see {@link AppUser#acceptsStamp}, and it is the stamp of
	 * the {@code user} given: a token is for the credentials the caller proved, so the user is the one that was read
	 * together with the password that was checked, or the one that the stamp of the caller's own token was checked
	 * against. A change of the credentials that commits after that, a reset or a closing, notes another stamp and ends
	 * the token, however late it is signed. A person whose credentials never changed has no stamp, and the token has no
	 * claim for it.
	 * <p>
	 * The issue time is cut to whole seconds, as a token carries it, so that the token and what the answer says of it,
	 * when it expires, agree to the second.
	 */
	IssuedToken issue(AppUser user) {
		Setup setup = setupOf(user);
		Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
		Instant expiresAt = now.plus(tokenLifetime);
		JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
			.issuer("multi-level-approval-system")
			.subject(user.id().value().toString())
			.issuedAt(now)
			.expiresAt(expiresAt)
			.claim("username", user.username());
		if (user.credentialsStamp() != null) {
			claims.claim(SecurityConfiguration.STAMP_CLAIM, user.credentialsStamp());
		}
		if (setup == null) {
			claims.claim(SecurityConfiguration.ROLES_CLAIM, List.of(user.role().name()));
		}
		else {
			claims.claim(SecurityConfiguration.SETUP_CLAIM, setup.name());
		}
		String token = jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build()))
			.getTokenValue();
		return new IssuedToken(token, expiresAt, UserProfile.of(user), setup);
	}

	/** The step the person has to take before they get their roles, or null when they have none. */
	private Setup setupOf(AppUser user) {
		if (user.passwordChangeRequired()) {
			return Setup.PASSWORD;
		}
		if (user.givesCodes() && !codes.linked(user.id())) {
			return Setup.CODE;
		}
		return null;
	}
}

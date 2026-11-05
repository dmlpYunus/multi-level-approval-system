package io.github.dmlpyunus.approvalsystem.identity;

import org.springframework.beans.factory.annotation.Value;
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
	 * @param setup the step the person has to take before they get their roles, or null when they have none: the token
	 * has their roles then
	 */
	record IssuedToken(String accessToken, Instant expiresAt, UserProfile user, Setup setup) {
	}

	private final AppUserRepository users;
	private final OneTimeCodes codes;
	private final PasswordEncoder passwords;
	private final JwtEncoder jwt;
	private final Clock clock;
	private final Duration tokenLifetime;

	AuthService(AppUserRepository users, OneTimeCodes codes, PasswordEncoder passwords, JwtEncoder jwt, Clock clock,
			@Value("${app.security.token-lifetime}") Duration tokenLifetime) {
		this.users = users;
		this.codes = codes;
		this.passwords = passwords;
		this.jwt = jwt;
		this.clock = clock;
		this.tokenLifetime = tokenLifetime;
	}

	/**
	 * Returns a token when the username and password match an active user. A password that takes more bytes than a hash
	 * holds is wrong whoever it is given for: nobody may choose one, and BCrypt would read only its first bytes, so a
	 * longer one would log in as the password it starts with. It is not checked at all.
	 */
	Optional<IssuedToken> logIn(String username, String password) {
		if (!UserRules.fitsTheHash(password)) {
			return Optional.empty();
		}
		return users.findByUsername(username)
			.filter(AppUser::canLogIn)
			.filter(user -> passwords.matches(password, user.passwordHash()))
			.map(this::issue);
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
	 * The issue time of a token is written in whole seconds, and has to stay so: the tokens that a change of someone's
	 * credentials ends are told from the ones issued after it by comparing the two, second by second, see
	 * {@link AppUser#acceptsTokenIssuedAt}. It is cut to whole seconds here, so that the token and what the answer says
	 * of it, when it expires, agree to the second.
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

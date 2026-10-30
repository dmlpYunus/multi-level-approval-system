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
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Checks passwords and issues access tokens. */
@Service
@Transactional(readOnly = true)
class AuthService {

	record IssuedToken(String accessToken, Instant expiresAt, UserProfile user) {
	}

	private final AppUserRepository users;
	private final PasswordEncoder passwords;
	private final JwtEncoder jwt;
	private final Clock clock;
	private final Duration tokenLifetime;

	AuthService(AppUserRepository users, PasswordEncoder passwords, JwtEncoder jwt, Clock clock,
			@Value("${app.security.token-lifetime}") Duration tokenLifetime) {
		this.users = users;
		this.passwords = passwords;
		this.jwt = jwt;
		this.clock = clock;
		this.tokenLifetime = tokenLifetime;
	}

	/** Returns a token when the username and password match an active user. */
	Optional<IssuedToken> logIn(String username, String password) {
		return users.findByUsername(username)
			.filter(AppUser::canLogIn)
			.filter(user -> passwords.matches(password, user.passwordHash()))
			.map(this::issue);
	}

	Optional<UserProfile> profile(UUID userId) {
		return users.findById(userId).map(UserProfile::of);
	}

	private IssuedToken issue(AppUser user) {
		Instant now = clock.instant();
		Instant expiresAt = now.plus(tokenLifetime);
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer("multi-level-approval-system")
			.subject(user.id().value().toString())
			.issuedAt(now)
			.expiresAt(expiresAt)
			.claim("username", user.username())
			.claim(SecurityConfiguration.ROLES_CLAIM, List.of(user.role().name()))
			.build();
		String token = jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
			.getTokenValue();
		return new IssuedToken(token, expiresAt, UserProfile.of(user));
	}
}

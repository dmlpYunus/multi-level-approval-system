package io.github.dmlpyunus.approvalsystem.identity;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

import java.util.UUID;

/**
 * Turns a token into who is calling, as {@link JwtAuthenticationConverter} does, but only for a token that still counts:
 * the person it was issued to must be there, with an open account, and their credentials must not have changed since it
 * was issued, see {@link AppUser#acceptsTokenIssuedAt}. Any other token is refused with a 401, whatever it carries: a
 * token that is signed and has not expired is no longer enough, so a person who is closed, or whose password or code
 * an admin reset, is out at their next call and not when their token expires.
 * <p>
 * It applies to every token, the ones of the first login included, on the steps of the first login as on every other
 * endpoint. It asks the database, one read for each call.
 */
class ActiveAccountTokens implements Converter<Jwt, AbstractAuthenticationToken> {

	/** What the 401 says: the same for every token that no longer counts, and nothing of the person. */
	static final String NO_LONGER_VALID = "The token is no longer valid.";

	private final JwtAuthenticationConverter roles;
	private final AppUserRepository users;

	ActiveAccountTokens(JwtAuthenticationConverter roles, AppUserRepository users) {
		this.roles = roles;
		this.users = users;
	}

	@Override
	public AbstractAuthenticationToken convert(Jwt token) {
		users.findById(personOf(token))
			.filter(AppUser::active)
			.filter(person -> person.acceptsTokenIssuedAt(token.getIssuedAt()))
			.orElseThrow(() -> new InvalidBearerTokenException(NO_LONGER_VALID));
		return roles.convert(token);
	}

	/** The person a token was issued to, which a token of ours always says. */
	private static UUID personOf(Jwt token) {
		String subject = token.getSubject();
		if (subject == null) {
			throw new InvalidBearerTokenException(NO_LONGER_VALID);
		}
		try {
			return UUID.fromString(subject);
		}
		catch (IllegalArgumentException e) {
			throw new InvalidBearerTokenException(NO_LONGER_VALID);
		}
	}
}

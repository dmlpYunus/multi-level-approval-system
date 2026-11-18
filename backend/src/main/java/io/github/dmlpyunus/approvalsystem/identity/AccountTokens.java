package io.github.dmlpyunus.approvalsystem.identity;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Says whether a token still counts: the person it was issued to is there, with an open account, and the credentials
 * the token was issued against are the ones they have, see {@link AppUser#acceptsStamp}. It is the one rule: the
 * security filter applies it to every call, and whatever holds something open with a token, such as a live stream,
 * asks it again when a change that ends tokens may have come in between, see {@link TokensEnded}.
 */
@Component
public class AccountTokens {

	private final AppUserRepository users;

	AccountTokens(AppUserRepository users) {
		this.users = users;
	}

	/** Whether the token still counts. A token that does not say who it was issued to, or says it badly, does not. */
	public boolean stillCounts(Jwt token) {
		UUID person = personOf(token);
		return person != null && users.findById(person)
			.filter(AppUser::active)
			.filter(found -> found.acceptsStamp(token.getClaimAsString(SecurityConfiguration.STAMP_CLAIM)))
			.isPresent();
	}

	/** The person a token was issued to, which a token of ours always says; null for one that does not. */
	private static UUID personOf(Jwt token) {
		String subject = token.getSubject();
		if (subject == null) {
			return null;
		}
		try {
			return UUID.fromString(subject);
		}
		catch (IllegalArgumentException e) {
			return null;
		}
	}
}

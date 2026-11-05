package io.github.dmlpyunus.approvalsystem;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Tokens signed with the key of the application, for the tests that need one that no login would issue. Public, for the
 * tests of other packages.
 */
public final class TestTokens {

	private TestTokens() {
	}

	/**
	 * A token for {@code person}, issued at {@code issuedAt} and good for ten minutes, that carries {@code claims} and
	 * no others: the roles, a step of the first login, the stamp of the person's credentials.
	 */
	public static String signed(JwtEncoder encoder, UUID person, Instant issuedAt, Map<String, Object> claims) {
		JwtClaimsSet.Builder token = JwtClaimsSet.builder()
			.issuer("multi-level-approval-system")
			.subject(person.toString())
			.issuedAt(issuedAt)
			.expiresAt(issuedAt.plusSeconds(600));
		claims.forEach(token::claim);
		return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), token.build()))
			.getTokenValue();
	}
}

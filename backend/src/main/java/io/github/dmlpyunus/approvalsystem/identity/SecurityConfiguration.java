package io.github.dmlpyunus.approvalsystem.identity;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * Stateless API security: callers log in once and send the returned JWT as a bearer token.
 * Each module states who may call its endpoints with {@code @PreAuthorize}.
 * <p>
 * A token with the claim {@code setup} belongs to a person who has a step of their first login to take, see
 * {@link Setup}. It has no roles, and it opens the setup steps and nothing else: not even an endpoint that asks for no
 * role, such as the live stream, which an authenticated caller may otherwise open. The rule is that a role is needed
 * for anything else, not that the setup claim is absent: a token that has neither opens the setup steps alone as
 * well, whatever kind of principal it makes, so that the rule fails closed.
 * <p>
 * What the container dispatches to the error page after a failure that nobody expected passes, whoever the caller is,
 * so that the answer stays the 500 it is and does not become a 403 for a setup token or a 401 for a public endpoint.
 * <p>
 * A token counts only while its person has an open account and the credentials it was issued against are the ones they
 * have, the tokens of the first login included, see {@link ActiveAccountTokens}.
 */
@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class SecurityConfiguration {

	static final String ROLES_CLAIM = "roles";

	/** What the name of a role is given in front of, as an authority. */
	static final String ROLE_PREFIX = "ROLE_";

	/** The claim that marks a setup token, with the step that is next as its value. */
	static final String SETUP_CLAIM = "setup";

	/**
	 * The claim that holds the stamp of the person's credentials, as the token was issued against it. It is not there
	 * for a person whose credentials never changed. See {@link AppUser#acceptsStamp}.
	 */
	static final String STAMP_CLAIM = "stamp";

	/** What application.yml falls back to without JWT_SECRET, for local runs. */
	static final String DEVELOPMENT_SECRET = "local-development-secret-change-me-0123456789";

	/** What a setup token may call, besides what is open to everyone: who the person is, and the steps themselves. */
	private static final String[] SETUP_STEPS = { "/api/auth/me", "/api/auth/password", "/api/auth/code/setup",
			"/api/auth/code/confirm" };

	/**
	 * Authenticated, and with a role: whatever is not a setup step is for someone who has finished their setup, and
	 * that is who has a role. A setup token never has one.
	 */
	private static final AuthorizationManager<RequestAuthorizationContext> WITH_A_ROLE = AuthorizationManagers.allOf(
			AuthenticatedAuthorizationManager.authenticated(),
			(authentication, request) -> new AuthorizationDecision(hasARole(authentication.get())));

	/** Only where calls come in: the run that recovers an admin is no web application, see {@link AdminRecovery}. */
	@Bean
	@ConditionalOnWebApplication(type = Type.SERVLET)
	SecurityFilterChain apiSecurity(HttpSecurity http, JwtAuthenticationConverter roles, AccountTokens tokens)
			throws Exception {
		return http
			// Tokens travel in the Authorization header, never in cookies, so CSRF does not apply.
			.csrf(csrf -> csrf.disable())
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(requests -> requests
				// The container's own dispatch to the error page, after a failure that nobody expected, is not a call
				// anyone made: it passes, so that the failure is answered with the 500 it is, to every caller
				.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
				.requestMatchers("/api/auth/login", "/api/config", "/api/demo/users", "/v3/api-docs/**",
						"/swagger-ui/**", "/swagger-ui.html", "/actuator/health")
				.permitAll()
				.requestMatchers(SETUP_STEPS).authenticated()
				.anyRequest().access(WITH_A_ROLE))
			.oauth2ResourceServer(server -> server
				.jwt(jwt -> jwt.jwtAuthenticationConverter(new ActiveAccountTokens(roles, tokens))))
			.build();
	}

	private static boolean hasARole(Authentication authentication) {
		return authentication != null && authentication.getAuthorities().stream()
			.anyMatch(authority -> authority.getAuthority() != null && authority.getAuthority().startsWith(ROLE_PREFIX));
	}

	@Bean
	JwtAuthenticationConverter jwtAuthenticationConverter() {
		JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
		roles.setAuthoritiesClaimName(ROLES_CLAIM);
		roles.setAuthorityPrefix(ROLE_PREFIX);
		JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(roles);
		return converter;
	}

	@Bean
	SecretKey jwtSigningKey(@Value("${app.security.jwt-secret}") String secret,
			@Value("${app.demo.enabled}") boolean demo) {
		return signingKey(secret, demo);
	}

	/**
	 * The key that signs and checks access tokens. The development secret in application.yml is public, so anyone
	 * could sign tokens with it: it is accepted only beside the demo users, whose passwords are public too.
	 */
	static SecretKey signingKey(String secret, boolean demo) {
		byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
		if (bytes.length < 32) {
			throw new IllegalStateException("app.security.jwt-secret must be at least 32 bytes long");
		}
		if (secret.equals(DEVELOPMENT_SECRET) && !demo) {
			throw new IllegalStateException("app.security.jwt-secret is the public development secret; "
					+ "set JWT_SECRET to a secret of your own when the demo data is off");
		}
		return new SecretKeySpec(bytes, "HmacSHA256");
	}

	@Bean
	JwtEncoder jwtEncoder(SecretKey jwtSigningKey) {
		return new NimbusJwtEncoder(new ImmutableSecret<>(jwtSigningKey));
	}

	@Bean
	JwtDecoder jwtDecoder(SecretKey jwtSigningKey) {
		return NimbusJwtDecoder.withSecretKey(jwtSigningKey).macAlgorithm(MacAlgorithm.HS256).build();
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}
}

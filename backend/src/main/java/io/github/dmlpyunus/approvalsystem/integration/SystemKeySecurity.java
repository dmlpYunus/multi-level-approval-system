package io.github.dmlpyunus.approvalsystem.integration;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

import java.io.IOException;

/**
 * The security of {@code /api/requests}: connected systems send their key as a bearer token, and nothing else is
 * accepted there, not even a user's token. This chain is tried first; the identity module's chain, which takes
 * users' tokens, stays in charge of every other URL.
 * <p>
 * It is there only where calls come in: the run that recovers an admin on the server is no web application.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = Type.SERVLET)
class SystemKeySecurity {

	/** Writes a ProblemDetail the way Spring MVC does. The entry point answers before MVC is reached. */
	private static final JacksonJsonHttpMessageConverter PROBLEMS = new JacksonJsonHttpMessageConverter();

	// Named apart from this class, whose own bean is called systemKeySecurity
	@Bean("systemKeyFilterChain")
	@Order(1)
	SecurityFilterChain systemKeySecurity(HttpSecurity http, ConnectedSystems systems) throws Exception {
		return http
			.securityMatcher("/api/requests/**")
			// Keys travel in the Authorization header, never in cookies, so CSRF does not apply.
			.csrf(csrf -> csrf.disable())
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(requests -> requests.anyRequest().hasRole(SystemKeyFilter.ROLE))
			.exceptionHandling(handling -> handling.authenticationEntryPoint(SystemKeySecurity::unauthorized))
			.addFilterBefore(new SystemKeyFilter(systems::authenticate), AuthorizationFilter.class)
			.build();
	}

	/**
	 * The answer to a call without a valid system key, whether it has no key, a user's token, a key nobody holds
	 * or the key of a closed system. It never repeats what was sent.
	 */
	private static void unauthorized(HttpServletRequest request, HttpServletResponse response,
			AuthenticationException exception) throws IOException {
		response.setStatus(HttpStatus.UNAUTHORIZED.value());
		response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
				"A valid system key is required.");
		PROBLEMS.write(problem, MediaType.APPLICATION_PROBLEM_JSON, new ServletServerHttpResponse(response));
	}
}

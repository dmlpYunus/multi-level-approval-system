package io.github.dmlpyunus.approvalsystem.integration;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Turns {@code Authorization: Bearer mlas_...} into a call made by the connected system the key belongs to: a
 * {@link SystemPrincipal} with the authority {@code ROLE_SYSTEM}. Any other call goes on as it is, anonymous, for
 * the chain to refuse.
 * <p>
 * A key that cannot be checked is not a bad key: when the lookup fails, as when the database cannot be reached, the
 * call is answered 503 and goes no further, so that its system does not take its key for revoked and stop sending.
 * <p>
 * SystemKeySecurity builds this filter itself and it is not a bean: Spring Boot adds every Filter bean to the
 * servlet chain for all URLs, which would run it outside the security chain it belongs to.
 */
final class SystemKeyFilter extends OncePerRequestFilter {

	/** The role of a call that carries the key of an active system. */
	static final String ROLE = "SYSTEM";

	private static final Logger log = LoggerFactory.getLogger(SystemKeyFilter.class);

	/** Writes a ProblemDetail the way Spring MVC does. This filter answers before MVC is reached. */
	private static final JacksonJsonHttpMessageConverter PROBLEMS = new JacksonJsonHttpMessageConverter();

	private static final String BEARER = "Bearer ";

	private static final List<GrantedAuthority> AUTHORITIES = AuthorityUtils.createAuthorityList("ROLE_" + ROLE);

	private final Function<String, Optional<SystemPrincipal>> authenticator;

	private final SecurityContextHolderStrategy holder = SecurityContextHolder.getContextHolderStrategy();

	private final SecurityContextRepository contexts = new RequestAttributeSecurityContextRepository();

	/**
	 * @param authenticator finds the active system a key belongs to, see {@link ConnectedSystems#authenticate}; it
	 * throws when it cannot tell
	 */
	SystemKeyFilter(Function<String, Optional<SystemPrincipal>> authenticator) {
		this.authenticator = authenticator;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String header = request.getHeader(HttpHeaders.AUTHORIZATION);
		if (header != null && header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
			Optional<SystemPrincipal> found;
			try {
				found = authenticator.apply(header.substring(BEARER.length()).trim());
			}
			catch (RuntimeException failure) {
				// Not only a DataAccessException: a database that is down can also surface as a transaction that
				// cannot begin
				unavailable(response, failure);
				return;
			}
			found.ifPresent(system -> signIn(system, request, response));
		}
		chain.doFilter(request, response);
	}

	/** Answers 503, as nothing is known of the key, and logs one line that names neither the header nor the key. */
	private static void unavailable(HttpServletResponse response, RuntimeException failure) throws IOException {
		log.warn("System keys cannot be checked: {}", failure.toString());
		response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
				"System keys cannot be checked right now. Try again later.");
		PROBLEMS.write(problem, MediaType.APPLICATION_PROBLEM_JSON, new ServletServerHttpResponse(response));
	}

	private void signIn(SystemPrincipal system, HttpServletRequest request, HttpServletResponse response) {
		SecurityContext context = holder.createEmptyContext();
		context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(system, null, AUTHORITIES));
		holder.setContext(context);
		// Kept for the rest of the request too, as the bearer token filter of the user chain does: a later dispatch,
		// such as the container's error page, then finds the system again and not an anonymous caller
		contexts.saveContext(context, request, response);
	}
}

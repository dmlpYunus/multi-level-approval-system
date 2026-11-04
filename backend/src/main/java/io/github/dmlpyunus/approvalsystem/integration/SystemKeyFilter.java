package io.github.dmlpyunus.approvalsystem.integration;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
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
 * SystemKeySecurity builds this filter itself and it is not a bean: Spring Boot adds every Filter bean to the
 * servlet chain for all URLs, which would run it outside the security chain it belongs to.
 */
final class SystemKeyFilter extends OncePerRequestFilter {

	/** The role of a call that carries the key of an active system. */
	static final String ROLE = "SYSTEM";

	private static final String BEARER = "Bearer ";

	private static final List<GrantedAuthority> AUTHORITIES = AuthorityUtils.createAuthorityList("ROLE_" + ROLE);

	private final Function<String, Optional<SystemPrincipal>> authenticator;

	private final SecurityContextHolderStrategy holder = SecurityContextHolder.getContextHolderStrategy();

	private final SecurityContextRepository contexts = new RequestAttributeSecurityContextRepository();

	/** @param authenticator finds the active system a key belongs to, see {@link ConnectedSystems#authenticate} */
	SystemKeyFilter(Function<String, Optional<SystemPrincipal>> authenticator) {
		this.authenticator = authenticator;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String header = request.getHeader(HttpHeaders.AUTHORIZATION);
		if (header != null && header.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
			authenticator.apply(header.substring(BEARER.length()).trim())
				.ifPresent(system -> signIn(system, request, response));
		}
		chain.doFilter(request, response);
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

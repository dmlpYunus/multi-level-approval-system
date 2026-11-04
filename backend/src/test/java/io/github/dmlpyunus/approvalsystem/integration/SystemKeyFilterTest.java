package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** What the system key filter makes of a call, with no application around it. */
class SystemKeyFilterTest {

	static final SystemPrincipal SYSTEM = new SystemPrincipal(UUID.randomUUID(), "price-change");

	final SystemKeyFilter filter = new SystemKeyFilter(
			key -> key.equals("mlas_good") ? Optional.of(SYSTEM) : Optional.empty());
	final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/requests/x");
	final AtomicReference<Authentication> seen = new AtomicReference<>();
	final AtomicBoolean continued = new AtomicBoolean();

	@AfterEach
	void clearContext() {
		SecurityContextHolder.clearContext();
	}

	/** Sends the call through the filter. {@code seen} is who the rest of the chain took the caller for. */
	void send(String authorization) throws Exception {
		if (authorization != null) {
			request.addHeader(HttpHeaders.AUTHORIZATION, authorization);
		}
		filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
			seen.set(SecurityContextHolder.getContext().getAuthentication());
			continued.set(true);
		});
	}

	@ParameterizedTest
	@ValueSource(strings = { "Bearer mlas_good", "bearer mlas_good", "BEARER   mlas_good  " })
	void theKeyOfAnActiveSystemSignsTheCallInAsThatSystem(String authorization) throws Exception {
		send(authorization);

		assertThat(continued).isTrue();
		assertThat(seen.get()).isNotNull().satisfies(authentication -> {
			assertThat(authentication.isAuthenticated()).isTrue();
			assertThat(authentication.getPrincipal()).isEqualTo(SYSTEM);
			// The key is not kept in the authentication
			assertThat(authentication.getCredentials()).isNull();
			assertThat(authentication.getAuthorities()).extracting(GrantedAuthority::getAuthority)
				.containsExactly("ROLE_SYSTEM");
		});
	}

	@Test
	void theSystemIsKeptForTheRestOfTheRequest() throws Exception {
		send("Bearer mlas_good");

		// A later dispatch of the same request, such as the container's error page, loads it from here. Without it,
		// a system whose request fails is told 401, as if its key were wrong, and not 500.
		SecurityContext kept = new RequestAttributeSecurityContextRepository().loadDeferredContext(request).get();

		assertThat(kept.getAuthentication()).isSameAs(seen.get());
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "Bearer mlas_unknown", "Bearer ", "Bearer", "Basic mlas_good", "mlas_good",
			"Token mlas_good" })
	void anyOtherCallGoesOnAnonymousForTheChainToRefuse(String authorization) throws Exception {
		send(authorization);

		assertThat(continued).isTrue();
		assertThat(seen.get()).isNull();
		assertThat(new RequestAttributeSecurityContextRepository().containsContext(request)).isFalse();
	}
}

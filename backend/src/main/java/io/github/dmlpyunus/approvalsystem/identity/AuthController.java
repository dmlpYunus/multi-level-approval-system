package io.github.dmlpyunus.approvalsystem.identity;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@Tag(name = "Authentication", description = "Log in to get a bearer token")
@RestController
@RequestMapping("/api/auth")
class AuthController {

	private final AuthService auth;

	AuthController(AuthService auth) {
		this.auth = auth;
	}

	@Operation(summary = "Log in", description = "Returns an access token. Send it as 'Authorization: Bearer <token>'. "
			+ "A person who has a step of their first login to take, choosing a password of their own or, for an "
			+ "approver or an admin, linking a phone, gets a token that opens only the steps of the first login and "
			+ "/api/auth/me; setup names the step that is next (PASSWORD or CODE). Without a step to take, setup is "
			+ "not there and the token has the person's role. A username or a password with a NUL character is a 400. A wrong "
			+ "username or password is a 401 with no reason; a right one-time password whose time is over is a 401 with "
			+ "the reason ONE_TIME_PASSWORD_EXPIRED.")
	// The return type has to allow the 401's problem too, so it tells the docs nothing of the 200
	@ApiResponse(responseCode = "200", description = "The token, and the step of the first login that is next, if any",
			content = @Content(schema = @Schema(implementation = LoginResponse.class)))
	@PostMapping("/login")
	ResponseEntity<?> login(@Valid @RequestBody Credentials credentials) {
		return auth.logIn(credentials.username(), credentials.password())
			.<ResponseEntity<?>>map(token -> ResponseEntity.ok(LoginResponse.of(token)))
			.orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED)
				.body(ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "Wrong username or password")));
	}

	@Operation(summary = "Who am I", description = "Also open to a token that has a step of the first login to take.")
	@GetMapping("/me")
	ResponseEntity<UserProfile> me(@AuthenticationPrincipal Jwt jwt) {
		return ResponseEntity.of(auth.profile(UUID.fromString(jwt.getSubject())));
	}

	/**
	 * A NUL character is refused in both: PostgreSQL takes none in text, and no password a person chooses has one.
	 * Spring MVC logs the bodies it reads at DEBUG level, so the password stays out of {@code toString}.
	 */
	record Credentials(@NotBlank @Pattern(regexp = UserRules.NO_NUL) String username,
			@NotBlank @Pattern(regexp = UserRules.NO_NUL) String password) {

		@Override
		public String toString() {
			return "Credentials[username=" + username + "]";
		}
	}

	/**
	 * What a login, and each step of the first login, answers with. Spring MVC logs the bodies it writes, the token among
	 * them, so the token is not in {@code toString}.
	 *
	 * @param setup the step to take before the person gets their roles, see {@link Setup}; not there when none is left
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	record LoginResponse(String accessToken, String tokenType, Instant expiresAt, UserProfile user, Setup setup) {

		static LoginResponse of(AuthService.IssuedToken token) {
			return new LoginResponse(token.accessToken(), "Bearer", token.expiresAt(), token.user(), token.setup());
		}

		@Override
		public String toString() {
			return "LoginResponse[user=" + user + ", setup=" + setup + "]";
		}
	}
}

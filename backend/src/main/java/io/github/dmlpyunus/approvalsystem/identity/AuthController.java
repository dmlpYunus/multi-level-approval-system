package io.github.dmlpyunus.approvalsystem.identity;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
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

	@Operation(summary = "Log in", description = "Returns an access token. Send it as 'Authorization: Bearer <token>'.")
	@PostMapping("/login")
	ResponseEntity<?> login(@Valid @RequestBody Credentials credentials) {
		return auth.logIn(credentials.username(), credentials.password())
			.<ResponseEntity<?>>map(token -> ResponseEntity
				.ok(new LoginResponse(token.accessToken(), "Bearer", token.expiresAt(), token.user())))
			.orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED)
				.body(ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "Wrong username or password")));
	}

	@Operation(summary = "Who am I")
	@GetMapping("/me")
	ResponseEntity<UserProfile> me(@AuthenticationPrincipal Jwt jwt) {
		return ResponseEntity.of(auth.profile(UUID.fromString(jwt.getSubject())));
	}

	record Credentials(@NotBlank String username, @NotBlank String password) {
	}

	record LoginResponse(String accessToken, String tokenType, Instant expiresAt, UserProfile user) {
	}
}

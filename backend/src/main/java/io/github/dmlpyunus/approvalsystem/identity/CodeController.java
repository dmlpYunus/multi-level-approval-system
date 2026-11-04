package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Tag(name = "One-time codes", description = "The codes that approving at some levels and every bypass ask for")
@RestController
@RequestMapping("/api/auth/code")
class CodeController {

	private final OneTimeCodes codes;
	private final Clock clock;

	CodeController(OneTimeCodes codes, Clock clock) {
		this.codes = codes;
		this.clock = clock;
	}

	@Operation(summary = "My current one-time code, for the demo",
			description = "Only while the demo data is on, where nobody has a phone to read the code from; otherwise, "
					+ "and for a caller who has no linked code, not found. The code is always the caller's own, "
					+ "never another person's. It is the code of the current 30-second step, and validUntil is when "
					+ "the step ends and the next code takes over.")
	@GetMapping("/demo")
	ResponseEntity<DemoCode> demoCode(@AuthenticationPrincipal Jwt caller) {
		UserId user = new UserId(UUID.fromString(caller.getSubject()));
		// Read first: when the step turns in between, validUntil is earlier than the code lasts, never later
		Instant validUntil = Totp.endOf(Totp.stepAt(clock.instant()));
		return ResponseEntity.of(codes.demoCode(user).map(code -> new DemoCode(code, validUntil)));
	}

	record DemoCode(String code, Instant validUntil) {
	}
}

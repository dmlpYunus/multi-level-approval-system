package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/** Shows the demo people their own code. It exists only with the demo data, as the demo seeders do. */
@Tag(name = "One-time codes", description = "The codes that approving at some levels, every bypass and an admin's "
		+ "changes of people, rules and systems ask for")
@RestController
@ConditionalOnBooleanProperty(name = "app.demo.enabled", matchIfMissing = true)
@RequestMapping("/api/auth/code")
class CodeController {

	private final OneTimeCodes codes;
	private final Clock clock;

	CodeController(OneTimeCodes codes, Clock clock) {
		this.codes = codes;
		this.clock = clock;
	}

	@Operation(summary = "My one-time code to use now, for the demo",
			description = "Only while the demo data is on, where nobody has a phone to read the code from: the "
					+ "endpoint does not exist otherwise, and a caller who has no linked code finds nothing here. The "
					+ "code is always the caller's own, never another person's, and one the server accepts while code "
					+ "entry is open (after too many wrong codes, every code is answered 429 for a while): the code of "
					+ "the current 30-second step, or of the next step once the current one was used. "
					+ "When both were used, code is null until the step turns. validUntil is when the current step "
					+ "ends: ask again then.")
	@GetMapping("/demo")
	ResponseEntity<DemoCode> demoCode(@AuthenticationPrincipal Jwt caller) {
		UserId user = new UserId(UUID.fromString(caller.getSubject()));
		if (!codes.linked(user)) {
			return ResponseEntity.notFound().build();
		}
		// Read first: when the step turns in between, validUntil is earlier than the code lasts, never later
		Instant validUntil = Totp.endOf(Totp.stepAt(clock.instant()));
		return ResponseEntity.ok(new DemoCode(codes.demoCode(user).orElse(null), validUntil));
	}

	/**
	 * The code to type, which is not in {@code toString}: Spring MVC logs the bodies it writes.
	 *
	 * @param code the code to type, or null while the server accepts none
	 * @param validUntil when the current step ends
	 */
	record DemoCode(String code, Instant validUntil) {

		@Override
		public String toString() {
			return "DemoCode[validUntil=" + validUntil + "]";
		}
	}
}

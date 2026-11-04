package io.github.dmlpyunus.approvalsystem.audit;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Audit trail",
		description = "Everything the approval engine did and every change an admin made, in one append-only, "
				+ "hash-chained record. A change an admin makes to a user, a connected system or a level's rule "
				+ "records who made it, when, what it changed and the values before and after, never a secret.")
@RestController
@RequestMapping("/api/audit")
class AuditController {

	static final int MAX_PAGE = 200;

	private final AuditTrail trail;

	AuditController(AuditTrail trail) {
		this.trail = trail;
	}

	@Operation(summary = "Admin: the trail, the latest entry first",
			description = "Up to `limit` entries (at most 200) before `before`, the lowest seq of the previous page. "
					+ "With `requestId`, every entry about that request instead, the earliest first.")
	@PreAuthorize("hasRole('ADMIN')")
	@GetMapping
	List<AuditEntryView> entries(@RequestParam(required = false) Long before,
			@RequestParam(defaultValue = "50") int limit, @RequestParam(required = false) UUID requestId) {
		if (requestId != null) {
			return trail.ofRequest(requestId);
		}
		return trail.latest(before, Math.clamp(limit, 1, MAX_PAGE));
	}

	@Operation(summary = "Admin: walk the whole chain and recompute every hash")
	@PreAuthorize("hasRole('ADMIN')")
	@GetMapping("/check")
	ChainCheck check() {
		return trail.check();
	}
}

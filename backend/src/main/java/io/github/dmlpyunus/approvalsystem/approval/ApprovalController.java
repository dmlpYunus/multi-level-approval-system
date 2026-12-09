package io.github.dmlpyunus.approvalsystem.approval;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalRuleViolation.Violation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Tag(name = "Approvals", description = "Decide on requests that wait for approval")
@RestController
@RequestMapping("/api/approvals")
class ApprovalController {

	/** Text without a NUL character: JSON allows it, and PostgreSQL's TEXT takes none. */
	private static final String NO_NUL = "[^\\x00]*";

	private final ApprovalService approvals;

	ApprovalController(ApprovalService approvals) {
		this.approvals = approvals;
	}

	@Operation(summary = "Admin: requests with a status, at most 200",
			description = "Pending ones are the 200 with the closest deadline, the most urgent first. With any other "
					+ "status, the 200 submitted last, the newest first.")
	@PreAuthorize("hasRole('ADMIN')")
	@GetMapping
	List<ApprovalView> withStatus(@RequestParam ApprovalStatus status) {
		return approvals.withStatus(status);
	}

	@Operation(summary = "Requests waiting for my decision, the most urgent first")
	@PreAuthorize("hasRole('APPROVER')")
	@GetMapping("/pending")
	List<ApprovalView> pending(@AuthenticationPrincipal Jwt caller) {
		return approvals.pendingFor(userOf(caller));
	}

	@Operation(summary = "Requests I decided since a moment, my latest decision first",
			description = "Every vote on them is visible, since the caller has decided.")
	@PreAuthorize("hasRole('APPROVER')")
	@GetMapping("/decided")
	List<ApprovalView> decided(@AuthenticationPrincipal Jwt caller, @RequestParam Instant since) {
		return approvals.decidedBy(userOf(caller), since);
	}

	@Operation(summary = "A request and its progress",
			description = "Votes appear once the caller has decided; admins see everything. "
					+ "An approver finds a request only when they may decide on it or decided on it; any other "
					+ "request, and their own, is not found.")
	@PreAuthorize("hasAnyRole('APPROVER', 'ADMIN')")
	@GetMapping("/{id}")
	ApprovalView get(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller, Authentication auth) {
		boolean admin = auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
		return approvals.view(new RequestId(id), userOf(caller), admin);
	}

	@Operation(summary = "Approve", description = "A reason is optional, at most 500 characters, with no NUL "
			+ "character, and a code has at most 32 characters (400 otherwise). "
			+ "The approver's one-time code is needed when the request asks for one (otpRequired). Without it, or "
			+ "with a code that is wrong, the answer is 403 and the violation CODE_REFUSED; with a code that was used "
			+ "before, 403 and CODE_USED: the next code is needed. After too many wrong codes in a row, code entry is "
			+ "closed for a while: the answer is 429 and CODE_LOCKED, to the right code too, and lockedUntil, an "
			+ "instant, says when it opens again. An approval that cannot "
			+ "be made is refused before the code is checked, so the code is neither used up nor counted: a request "
			+ "that is not pending or is past its deadline (409), or an approver who is not eligible (403) or has "
			+ "decided already (409). A code that is accepted is used up even when the approval then fails (a 409 "
			+ "because the request was decided meanwhile, for example): the next try needs the next code. A code sent "
			+ "where none is asked is ignored. An approver's own request is not found.")
	@PreAuthorize("hasRole('APPROVER')")
	@PostMapping("/{id}/approve")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void approve(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller,
			@Valid @RequestBody(required = false) Approval body) {
		RequestId requestId = new RequestId(id);
		String reason = body == null ? null : body.reason();
		String code = body == null ? null : body.code();
		decideAsApprover(requestId, () -> approvals.approve(requestId, userOf(caller), reason, code));
	}

	@Operation(summary = "Reject", description = "A reason is optional, at most 500 characters, with no NUL "
			+ "character (400 otherwise). No code is asked. An approver's own request is not found.")
	@PreAuthorize("hasRole('APPROVER')")
	@PostMapping("/{id}/reject")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void reject(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller,
			@Valid @RequestBody(required = false) OptionalReason body) {
		RequestId requestId = new RequestId(id);
		String reason = body == null ? null : body.reason();
		decideAsApprover(requestId, () -> approvals.reject(requestId, userOf(caller), reason));
	}

	@Operation(summary = "Admin: approve alone, skipping the quorum", description = "A reason is required. "
			+ "The admin's one-time code is needed on every bypass, whatever the request's level. A reason or a code "
			+ "that is missing or blank is a 400, and so is a reason of more than 500 characters or with a NUL "
			+ "character, and a code of more than 32. A code that is wrong is a 403 with the violation CODE_REFUSED, "
			+ "and one that was used before a 403 with CODE_USED: the next code is needed. After too many wrong codes "
			+ "in a row, code entry is closed for a while: the answer is 429 and CODE_LOCKED, to the right code too, "
			+ "and lockedUntil, an instant, says when it opens again. "
			+ "A bypass of a request that is not pending or past its deadline (409) is refused before the code is "
			+ "checked, so the code is neither used up nor counted. A code that is accepted is used up even when the "
			+ "bypass then fails (a 409 because the request was decided meanwhile, for example): the next try needs "
			+ "the next code.")
	@PreAuthorize("hasRole('ADMIN')")
	@PostMapping("/{id}/bypass")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void bypass(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller,
			@Valid @RequestBody Bypass body) {
		approvals.bypass(new RequestId(id), userOf(caller), body.reason(), body.code());
	}

	@Operation(summary = "Admin: reject alone", description = "A reason is required, at most 500 characters, with no "
			+ "NUL character (400 otherwise). No code is asked.")
	@PreAuthorize("hasRole('ADMIN')")
	@PostMapping("/{id}/admin-reject")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void adminReject(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller,
			@Valid @RequestBody Reason body) {
		approvals.rejectAsAdmin(new RequestId(id), userOf(caller), body.reason());
	}

	/** An approver does not find a request they made, so deciding on it answers like a request that does not exist. */
	private static void decideAsApprover(RequestId id, Runnable decision) {
		try {
			decision.run();
		}
		catch (ApprovalRuleViolation e) {
			if (e.violation() == Violation.OWN_REQUEST) {
				throw new UnknownApprovalRequest(id);
			}
			throw e;
		}
	}

	private static UserId userOf(Jwt caller) {
		return new UserId(UUID.fromString(caller.getSubject()));
	}

	record Reason(@NotBlank @Size(min = 1, max = Decision.MAX_REASON_LENGTH) @Pattern(regexp = NO_NUL) String reason) {
	}

	record OptionalReason(@Size(max = Decision.MAX_REASON_LENGTH) @Pattern(regexp = NO_NUL) String reason) {
	}

	/**
	 * The reason and the approver's one-time code, which only a request that asks for one needs. Spring MVC logs the
	 * bodies it reads at DEBUG level, so the code is not in {@code toString}.
	 */
	record Approval(@Size(max = Decision.MAX_REASON_LENGTH) @Pattern(regexp = NO_NUL) String reason,
			@Size(max = CodeVerifier.MAX_CODE_LENGTH) String code) {

		@Override
		public String toString() {
			return "Approval[]";
		}
	}

	/** The admin's reason and one-time code. The code is not in {@code toString}, as {@link Approval}'s is not. */
	record Bypass(@NotBlank @Size(min = 1, max = Decision.MAX_REASON_LENGTH) @Pattern(regexp = NO_NUL) String reason,
			@NotBlank @Size(min = 1, max = CodeVerifier.MAX_CODE_LENGTH) String code) {

		@Override
		public String toString() {
			return "Bypass[]";
		}
	}
}

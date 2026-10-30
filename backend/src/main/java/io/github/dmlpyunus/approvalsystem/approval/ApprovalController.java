package io.github.dmlpyunus.approvalsystem.approval;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Approvals", description = "Decide on requests that wait for approval")
@RestController
@RequestMapping("/api/approvals")
class ApprovalController {

	private final ApprovalService approvals;

	ApprovalController(ApprovalService approvals) {
		this.approvals = approvals;
	}

	@Operation(summary = "Admin: every request with a status, the most urgent first")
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

	@Operation(summary = "A request and its progress")
	@PreAuthorize("hasAnyRole('APPROVER', 'ADMIN')")
	@GetMapping("/{id}")
	ApprovalView get(@PathVariable UUID id) {
		return approvals.view(new RequestId(id));
	}

	@Operation(summary = "Approve")
	@PreAuthorize("hasRole('APPROVER')")
	@PostMapping("/{id}/approve")
	ResponseEntity<Void> approve(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller) {
		approvals.approve(new RequestId(id), userOf(caller));
		return ResponseEntity.noContent().build();
	}

	@Operation(summary = "Reject")
	@PreAuthorize("hasRole('APPROVER')")
	@PostMapping("/{id}/reject")
	ResponseEntity<Void> reject(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller) {
		approvals.reject(new RequestId(id), userOf(caller));
		return ResponseEntity.noContent().build();
	}

	@Operation(summary = "Admin: approve alone, skipping the quorum", description = "A reason is required.")
	@PreAuthorize("hasRole('ADMIN')")
	@PostMapping("/{id}/bypass")
	ResponseEntity<Void> bypass(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller,
			@Valid @RequestBody Reason body) {
		approvals.bypass(new RequestId(id), userOf(caller), body.reason());
		return ResponseEntity.noContent().build();
	}

	@Operation(summary = "Admin: reject alone", description = "A reason is required.")
	@PreAuthorize("hasRole('ADMIN')")
	@PostMapping("/{id}/admin-reject")
	ResponseEntity<Void> adminReject(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller,
			@Valid @RequestBody Reason body) {
		approvals.rejectAsAdmin(new RequestId(id), userOf(caller), body.reason());
		return ResponseEntity.noContent().build();
	}

	private static UserId userOf(Jwt caller) {
		return new UserId(UUID.fromString(caller.getSubject()));
	}

	record Reason(@NotBlank String reason) {
	}
}

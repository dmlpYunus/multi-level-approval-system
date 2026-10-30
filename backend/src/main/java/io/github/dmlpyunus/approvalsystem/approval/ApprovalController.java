package io.github.dmlpyunus.approvalsystem.approval;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

// The caller is identified by the X-User-Id header until authentication is added.
@Tag(name = "Approvals", description = "Decide on requests that wait for approval")
@RestController
@RequestMapping("/api/approvals")
class ApprovalController {

	private final ApprovalService approvals;

	ApprovalController(ApprovalService approvals) {
		this.approvals = approvals;
	}

	@Operation(summary = "Requests waiting for my decision, the most urgent first")
	@GetMapping("/pending")
	List<ApprovalView> pending(@RequestHeader("X-User-Id") UUID user) {
		return approvals.pendingFor(new UserId(user));
	}

	@Operation(summary = "A request and its progress")
	@GetMapping("/{id}")
	ApprovalView get(@PathVariable UUID id) {
		return approvals.view(new RequestId(id));
	}

	@Operation(summary = "Approve")
	@PostMapping("/{id}/approve")
	ResponseEntity<Void> approve(@PathVariable UUID id, @RequestHeader("X-User-Id") UUID user) {
		approvals.approve(new RequestId(id), new UserId(user));
		return ResponseEntity.noContent().build();
	}

	@Operation(summary = "Reject")
	@PostMapping("/{id}/reject")
	ResponseEntity<Void> reject(@PathVariable UUID id, @RequestHeader("X-User-Id") UUID user) {
		approvals.reject(new RequestId(id), new UserId(user));
		return ResponseEntity.noContent().build();
	}

	@Operation(summary = "Admin: approve alone, skipping the quorum", description = "A reason is required.")
	@PostMapping("/{id}/bypass")
	ResponseEntity<Void> bypass(@PathVariable UUID id, @RequestHeader("X-User-Id") UUID user,
			@Valid @RequestBody Reason body) {
		approvals.bypass(new RequestId(id), new UserId(user), body.reason());
		return ResponseEntity.noContent().build();
	}

	@Operation(summary = "Admin: reject alone", description = "A reason is required.")
	@PostMapping("/{id}/admin-reject")
	ResponseEntity<Void> adminReject(@PathVariable UUID id, @RequestHeader("X-User-Id") UUID user,
			@Valid @RequestBody Reason body) {
		approvals.rejectAsAdmin(new RequestId(id), new UserId(user), body.reason());
		return ResponseEntity.noContent().build();
	}

	record Reason(@NotBlank String reason) {
	}
}

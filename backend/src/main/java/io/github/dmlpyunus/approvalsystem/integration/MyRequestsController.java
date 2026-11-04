package io.github.dmlpyunus.approvalsystem.integration;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Tag(name = "My requests", description = "What a requester sent through the connected systems, and where it stands")
@RestController
@RequestMapping("/api/my-requests")
class MyRequestsController {

	/** How many settled requests follow the ones that wait. */
	static final int SETTLED_SHOWN = 10;

	private final ApprovalService approvals;
	private final ConnectedSystems systems;

	MyRequestsController(ApprovalService approvals, ConnectedSystems systems) {
		this.approvals = approvals;
		this.systems = systems;
	}

	@Operation(summary = "My requests: the ones awaiting approval, then the last " + SETTLED_SHOWN + " settled",
			description = "The requests waiting for approval, the closest deadline first, then the " + SETTLED_SHOWN
					+ " latest settled ones, the latest submitted first. Of each: its id, its type, what a request of "
					+ "that type is called (missing when no system sends the type), its title, its status, when it "
					+ "was submitted and, while it waits, the time by which it must be decided. Nothing of how a "
					+ "request is decided: no level, approval counts, approvers or reasons.")
	@PreAuthorize("hasRole('REQUESTER')")
	@GetMapping
	List<MyRequestView> myRequests(@AuthenticationPrincipal Jwt caller) {
		Map<String, String> kinds = systems.requestTypes().stream()
			.collect(Collectors.toMap(RequestTypeView::type, RequestTypeView::name));
		return MyRequestView.listOf(approvals.requestedBy(userOf(caller), SETTLED_SHOWN), kinds);
	}

	private static UserId userOf(Jwt caller) {
		return new UserId(UUID.fromString(caller.getSubject()));
	}
}

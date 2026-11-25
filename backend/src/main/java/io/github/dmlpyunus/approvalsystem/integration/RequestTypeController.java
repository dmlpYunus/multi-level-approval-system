package io.github.dmlpyunus.approvalsystem.integration;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Request types", description = "What the requests of each connected system are called")
@RestController
@RequestMapping("/api/request-types")
class RequestTypeController {

	private final ConnectedSystems systems;

	RequestTypeController(ConnectedSystems systems) {
		this.systems = systems;
	}

	@Operation(summary = "Every request type, by the name of its system",
			description = "The type a request is filed under, what a request of that type is called in Turkish and in "
					+ "English (either may be missing, not both) and the system that sends it. Closed systems are "
					+ "listed too. Requesters, approvers and admins only.")
	@PreAuthorize("hasAnyRole('REQUESTER', 'APPROVER', 'ADMIN')")
	@GetMapping
	List<RequestTypeView> requestTypes() {
		return systems.requestTypes();
	}
}

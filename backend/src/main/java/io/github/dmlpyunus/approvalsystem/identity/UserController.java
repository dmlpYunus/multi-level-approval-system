package io.github.dmlpyunus.approvalsystem.identity;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Users", description = "Who is who, for staff screens")
@RestController
@RequestMapping("/api/users")
class UserController {

	private final UserLookup users;

	UserController(UserLookup users) {
		this.users = users;
	}

	@Operation(summary = "Every user, by display name", description = "Approvers and admins only.")
	@PreAuthorize("hasAnyRole('APPROVER', 'ADMIN')")
	@GetMapping
	List<UserSummary> all() {
		return users.all();
	}
}

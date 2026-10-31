package io.github.dmlpyunus.approvalsystem.policy;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Policies", description = "Severity levels and their approval rules")
@RestController
@RequestMapping("/api/policies")
class PolicyController {

	private final PolicyCatalog catalog;

	PolicyController(PolicyCatalog catalog) {
		this.catalog = catalog;
	}

	@Operation(summary = "Every severity level and its policy", description = "Approvers and admins only. "
			+ "Traders must not learn the thresholds.")
	@PreAuthorize("hasAnyRole('APPROVER', 'ADMIN')")
	@GetMapping
	List<PolicyView> all() {
		return catalog.all();
	}
}

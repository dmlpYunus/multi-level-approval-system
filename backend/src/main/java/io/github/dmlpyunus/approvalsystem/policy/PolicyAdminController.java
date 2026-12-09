package io.github.dmlpyunus.approvalsystem.policy;

import io.github.dmlpyunus.approvalsystem.approval.CodeVerifier;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@Tag(name = "Policies", description = "Severity levels and their approval rules")
@RestController
@RequestMapping("/api/admin/policies")
class PolicyAdminController {

	private final PolicyEditor editor;

	PolicyAdminController(PolicyEditor editor) {
		this.editor = editor;
	}

	@Operation(summary = "Admin: change the rule of a level",
			description = "Gives a level its rule: how many approvals it needs (a number of at least 1, a majority or "
					+ "all), the time limit in seconds (60 to 86400), whether approving asks for a code, and whether an "
					+ "SMS is sent. Requests made afterwards follow it; a request that is waiting keeps the rule it was "
					+ "made under. Level 0 always passes without approval and cannot change (409), no other level can "
					+ "pass without approval (400), and a level that does not exist is not found (404). The change goes "
					+ "into the audit trail with its values before and after; saving the rule a level already has "
					+ "records nothing, and takes the code all the same. The admin's one-time code goes in the "
					+ "X-One-Time-Code header, of at most 32 characters (400 otherwise). Without it, or with a code that "
					+ "is wrong, the answer is 403 with the violation CODE_REFUSED; with a code that was used before, 403 "
					+ "with CODE_USED: the next code is needed. After too many wrong codes in a row, code entry is closed "
					+ "for a while: 429 with CODE_LOCKED, to the right code too. Every other refusal comes before the "
					+ "code is checked, so the code is neither used up nor counted for it.")
	@PreAuthorize("hasRole('ADMIN')")
	@PutMapping("/{level}")
	PolicyView changeRule(@PathVariable int level, @AuthenticationPrincipal Jwt caller,
			@Valid @RequestBody PolicyChange change,
			@Parameter(description = "The admin's one-time code")
			@RequestHeader(name = CodeVerifier.HEADER, required = false)
			@Size(max = CodeVerifier.MAX_CODE_LENGTH) String code) {
		return editor.change(UUID.fromString(caller.getSubject()), level, change, code);
	}
}

package io.github.dmlpyunus.approvalsystem.integration;

import io.github.dmlpyunus.approvalsystem.integration.SystemRequests.Submitted;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@Tag(name = "Connected systems", description = "Put requests behind the gate with a system key, and follow them")
@SecurityRequirement(name = "systemKey")
@ApiResponse(responseCode = "401", description = "The call carries no valid system key: none, an unknown one, the key "
		+ "of a closed system, or a user's token.",
		content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
				schema = @Schema(implementation = ProblemDetail.class)))
@ApiResponse(responseCode = "503", description = "The key could not be checked just now, so nothing is known of it. "
		+ "Send the call again later.",
		content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
				schema = @Schema(implementation = ProblemDetail.class)))
@PreAuthorize("hasRole('SYSTEM')")
@RestController
@RequestMapping("/api/requests")
class RequestController {

	private final SystemRequests requests;

	RequestController(SystemRequests requests) {
		this.requests = requests;
	}

	@Operation(summary = "Put a request behind the gate",
			description = "The id is the system's own and is unique among its requests. Sending an id again with the "
					+ "same content opens nothing new and answers 200 with the request found, so a call whose answer "
					+ "was lost can be sent again; the same id with other content is 409. The answer is 422 when "
					+ "requestedBy is not the username of an active user or the level has no policy. Level 0 is "
					+ "approved at once.")
	@ApiResponse(responseCode = "201", description = "The request is behind the gate. Location is where it is read.",
			headers = @Header(name = HttpHeaders.LOCATION, description = "The URL of the request, /api/requests/{id}",
					schema = @Schema(type = "string", format = "uri")),
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = SystemRequestView.class)))
	@ApiResponse(responseCode = "200", description = "The id was sent before with the same content: the request that "
			+ "was found, and nothing new is opened.",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = SystemRequestView.class)))
	@ApiResponse(responseCode = "400", description = "The body is not valid: a field is missing or blank, a text is "
			+ "over its limit or has a NUL character, or there are more details than allowed.",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The id was sent before with other content.",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "422", description = "requestedBy is not the username of an active user, or the level "
			+ "has no policy.",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@PostMapping
	ResponseEntity<SystemRequestView> open(@AuthenticationPrincipal SystemPrincipal system,
			@Valid @RequestBody NewRequest request) {
		Submitted submitted;
		try {
			submitted = requests.submit(system, request);
		}
		catch (DataIntegrityViolationException failed) {
			// Another call with this id committed first, and this call's transaction, with the request and the audit
			// entry it began, was rolled back. The request is looked up in a new transaction, as a retry would find it.
			// Where the system has none under the id nothing was lost to a race: the database refused something else,
			// and that failure is what is told, not a request that is missing.
			return ResponseEntity.ok(requests.existing(system, request).orElseThrow(() -> failed));
		}
		SystemRequestView view = submitted.view();
		if (!submitted.created()) {
			return ResponseEntity.ok(view);
		}
		return ResponseEntity
			.created(ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").build(view.id()))
			.body(view);
	}

	@Operation(summary = "Where a request stands", description = "The status and, while the request waits for "
			+ "approval, the time by which it must be decided. A request of another system is not found.")
	@ApiResponse(responseCode = "200", description = "Where the request stands.",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = SystemRequestView.class)))
	@ApiResponse(responseCode = "404", description = "The system sent no request with this id.",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@GetMapping("/{id}")
	SystemRequestView get(@AuthenticationPrincipal SystemPrincipal system, @PathVariable String id) {
		return requests.find(system, id);
	}

	@Operation(summary = "Cancel a request that is waiting for approval", description = "Cancels it on behalf of the "
			+ "person it was sent for. A request that is no longer waiting answers 409, and a request of another "
			+ "system is not found.")
	@ApiResponse(responseCode = "204", description = "The request is cancelled.")
	@ApiResponse(responseCode = "404", description = "The system sent no request with this id.",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The request is no longer waiting for approval.",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@PostMapping("/{id}/cancel")
	ResponseEntity<Void> cancel(@AuthenticationPrincipal SystemPrincipal system, @PathVariable String id) {
		requests.cancel(system, id);
		return ResponseEntity.noContent().build();
	}
}

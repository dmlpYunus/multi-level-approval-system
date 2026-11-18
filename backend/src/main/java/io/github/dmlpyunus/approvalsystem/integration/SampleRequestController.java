package io.github.dmlpyunus.approvalsystem.integration;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalView;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * The admin's button for a sample request. It exists only with the demo data: without it the path is not mapped and
 * answers 404, whatever app.demo.sample-requests.enabled says.
 */
@Tag(name = "Sample requests", description = "With the demo data, the demo systems send sample requests: when the "
		+ "application starts and when an approver or an admin logs in, each one that has none pending, and when an "
		+ "admin asks for one")
@RestController
@RequestMapping("/api/admin/sample-requests")
@PreAuthorize("hasRole('ADMIN')")
@ConditionalOnBooleanProperty(name = "app.demo.enabled", matchIfMissing = true)
class SampleRequestController {

	private final DemoSampleSender samples;
	private final ApprovalService approvals;
	private final ConnectedSystemRepository systems;

	SampleRequestController(DemoSampleSender samples, ApprovalService approvals, ConnectedSystemRepository systems) {
		this.samples = samples;
		this.approvals = approvals;
		this.systems = systems;
	}

	@Operation(summary = "Admin: send a sample request",
			description = "Exists only with the demo data: without it the answer is 404. The demo system that has "
					+ "sent fewer requests sends its next sample, the announcement system where the two have sent as "
					+ "many, through the path a system's own call takes. A system that cannot send, as it or the "
					+ "person its samples are for is closed or the gate refuses its sample, is passed over for the "
					+ "other. The request reaches the approvers as any request does.")
	@ApiResponse(responseCode = "201", description = "The sample is behind the gate: the name of the system that sent "
			+ "it, its title, and the gate's id for the request.",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = SentSample.class)))
	@ApiResponse(responseCode = "409", description = "Neither demo system can send a sample: each is closed, the "
			+ "person its samples are for is closed, or the gate refused its sample.",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	SentSample sendSample() {
		SystemRequestView sent = samples.sendNext();
		// The request as the gate holds it, which another call may have opened at the same moment
		ApprovalView request = approvals.view(new RequestId(sent.requestId()));
		String system = systems.findByCode(request.subject().type()).map(ConnectedSystem::name).orElseThrow();
		return new SentSample(system, request.title(), sent.requestId());
	}

	/**
	 * What the button sent.
	 *
	 * @param system the name of the demo system that sent it
	 * @param requestId the gate's id for the request
	 */
	record SentSample(String system, String title, UUID requestId) {
	}
}

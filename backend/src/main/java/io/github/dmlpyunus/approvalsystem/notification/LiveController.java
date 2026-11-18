package io.github.dmlpyunus.approvalsystem.notification;

import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.AccountTokens;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

@Tag(name = "Live updates", description = "Tells the web app what changed, as server-sent events")
@RestController
@RequestMapping("/api/live")
class LiveController {

	private final LiveUpdates live;
	private final AccountTokens accountTokens;
	private final Clock clock;

	LiveController(LiveUpdates live, AccountTokens accountTokens, Clock clock) {
		this.live = live;
		this.accountTokens = accountTokens;
		this.clock = clock;
	}

	@Operation(summary = "A stream of what changed for me",
			description = "`request` when a request I may decide on (any request, for an admin) is submitted, gets a "
					+ "decision or closes: `{\"requestId\": \"…\", \"change\": \"SUBMITTED\" | \"DECIDED\" | \"CLOSED\"}`. "
					+ "`order` when one of my orders is placed or settles: `{\"orderId\": \"…\"}`. "
					+ "`mine` when a request I sent is submitted or closes (approved, rejected, expired or cancelled), "
					+ "and not when someone decides on it: `{}`. "
					+ "`alert` for admins, of what they are also told of by e-mail or SMS: another admin approved a "
					+ "request by bypass (the admin who did it does not hear it), the approvals a request needs were "
					+ "reduced to its eligible approvers, or none of its approvers is eligible: `{\"requestId\": \"…\", "
					+ "\"alert\": \"BYPASS\" | \"QUORUM_REDUCED\" | \"NO_APPROVER\"}`. "
					+ "`inbox` when a message was written for me, only while the demo data is on, for the test mailbox "
					+ "and phone to show it (`/api/inbox`): `{}`. "
					+ "Load what changed through the API. The stream ends when the token expires, and at once when an admin "
					+ "closes the account or resets the password or the code, and when the person chooses a new password, "
					+ "which ends their other streams: the token is refused from then on.")
	@ApiResponse(responseCode = "200", description = "Server-sent events",
			content = @Content(mediaType = MediaType.TEXT_EVENT_STREAM_VALUE, schema = @Schema(type = "string")))
	@PreAuthorize("isAuthenticated()")
	@GetMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	ResponseEntity<SseEmitter> liveStream(@AuthenticationPrincipal Jwt caller, Authentication auth) {
		boolean admin = auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
		UserId user = new UserId(UUID.fromString(caller.getSubject()));
		// Register first, check after. The token passed the filter some time ago, and a change that ends tokens can be
		// committed before the stream is registered: its TokensEnded then finds no stream to end. A check before
		// registering would leave that gap open. Checked after, either the change was committed before the check, which
		// sees it, or after the registration, which its TokensEnded finds and ends.
		SseEmitter emitter = live.open(user, admin, Duration.between(clock.instant(), caller.getExpiresAt()),
				() -> accountTokens.stillCounts(caller));
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			// nginx passes each event on as it comes instead of buffering the stream
			.header("X-Accel-Buffering", "no")
			.body(emitter);
	}
}

package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.UUID;

@Tag(name = "Orders", description = "Place and follow stock orders (the demo domain)")
@RestController
@RequestMapping("/api/orders")
class OrderController {

	private final TradingService trading;

	private final RequesterContextService contexts;

	OrderController(TradingService trading, RequesterContextService contexts) {
		this.trading = trading;
		this.contexts = contexts;
	}

	@Operation(summary = "Place an order", description = "The system sets the severity level from the amount. "
			+ "The trader neither chooses nor sees it.")
	@ApiResponse(responseCode = "201", description = "The order is placed and waits for approval. Location is where "
			+ "it is read.",
			headers = @Header(name = HttpHeaders.LOCATION, description = "The URL of the order, /api/orders/{id}",
					schema = @Schema(type = "string", format = "uri")),
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = OrderView.class)))
	@PreAuthorize("hasRole('TRADER')")
	@PostMapping
	ResponseEntity<OrderView> place(@AuthenticationPrincipal Jwt caller, @Valid @RequestBody PlaceOrder order) {
		OrderView placed = trading.placeOrder(userOf(caller), order).forTrader();
		return ResponseEntity
			.created(ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").build(placed.id()))
			.body(placed);
	}

	@Operation(summary = "My orders, newest first")
	@PreAuthorize("hasRole('TRADER')")
	@GetMapping
	List<OrderView> mine(@AuthenticationPrincipal Jwt caller) {
		return trading.ordersOf(userOf(caller)).stream().map(OrderView::forTrader).toList();
	}

	@Operation(summary = "An order", description = "Traders see only their own orders, without the level; "
			+ "approvers and admins see all.")
	@GetMapping("/{id}")
	OrderView get(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller) {
		OrderView order = trading.find(id);
		if (isStaff()) {
			return order;
		}
		if (!order.traderId().equals(userOf(caller).value())) {
			throw new UnknownOrder(id); // do not reveal that someone else's order exists
		}
		return order.forTrader();
	}

	@Operation(summary = "Who is behind an order",
			description = "The trader, their last ten settled orders, and signals such as an unusual amount. Staff only.")
	@PreAuthorize("hasAnyRole('APPROVER', 'ADMIN')")
	@GetMapping("/{id}/requester-context")
	RequesterContext requesterContext(@PathVariable UUID id) {
		return contexts.of(id);
	}

	@Operation(summary = "Cancel an order that is waiting for approval")
	@PreAuthorize("hasRole('TRADER')")
	@PostMapping("/{id}/cancel")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void cancel(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller) {
		trading.cancel(id, userOf(caller));
	}

	private static UserId userOf(Jwt caller) {
		return new UserId(UUID.fromString(caller.getSubject()));
	}

	private static boolean isStaff() {
		return SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
			.anyMatch(a -> a.getAuthority().equals("ROLE_APPROVER") || a.getAuthority().equals("ROLE_ADMIN"));
	}
}

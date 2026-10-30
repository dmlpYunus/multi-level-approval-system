package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.UUID;

@Tag(name = "Orders", description = "Place and follow stock orders (the demo domain)")
@RestController
@RequestMapping("/api/orders")
class OrderController {

	private final TradingService trading;

	OrderController(TradingService trading) {
		this.trading = trading;
	}

	@Operation(summary = "Place an order", description = "The severity level follows the amount. "
			+ "requestedLevel is optional and may only raise it.")
	@PreAuthorize("hasRole('TRADER')")
	@PostMapping
	ResponseEntity<OrderView> place(@AuthenticationPrincipal Jwt caller, @Valid @RequestBody PlaceOrder order) {
		OrderView placed = trading.placeOrder(userOf(caller), order);
		return ResponseEntity
			.created(ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").build(placed.id()))
			.body(placed);
	}

	@Operation(summary = "My orders, newest first")
	@PreAuthorize("hasRole('TRADER')")
	@GetMapping
	List<OrderView> mine(@AuthenticationPrincipal Jwt caller) {
		return trading.ordersOf(userOf(caller));
	}

	@Operation(summary = "An order", description = "Traders see only their own orders; approvers and admins see all.")
	@GetMapping("/{id}")
	OrderView get(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller) {
		OrderView order = trading.find(id);
		if (!isStaff() && !order.traderId().equals(userOf(caller).value())) {
			throw new UnknownOrder(id); // do not reveal that someone else's order exists
		}
		return order;
	}

	@Operation(summary = "Cancel an order that is waiting for approval")
	@PreAuthorize("hasRole('TRADER')")
	@PostMapping("/{id}/cancel")
	ResponseEntity<Void> cancel(@PathVariable UUID id, @AuthenticationPrincipal Jwt caller) {
		trading.cancel(id, userOf(caller));
		return ResponseEntity.noContent().build();
	}

	private static UserId userOf(Jwt caller) {
		return new UserId(UUID.fromString(caller.getSubject()));
	}

	private static boolean isStaff() {
		return SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
			.anyMatch(a -> a.getAuthority().equals("ROLE_APPROVER") || a.getAuthority().equals("ROLE_ADMIN"));
	}
}

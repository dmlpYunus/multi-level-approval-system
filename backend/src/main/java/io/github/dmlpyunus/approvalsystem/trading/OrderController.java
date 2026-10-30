package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.UUID;

// The caller is identified by the X-User-Id header until authentication is added.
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
	@PostMapping
	ResponseEntity<OrderView> place(@RequestHeader("X-User-Id") UUID user, @Valid @RequestBody PlaceOrder order) {
		OrderView placed = trading.placeOrder(new UserId(user), order);
		return ResponseEntity
			.created(ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").build(placed.id()))
			.body(placed);
	}

	@Operation(summary = "My orders, newest first")
	@GetMapping
	List<OrderView> mine(@RequestHeader("X-User-Id") UUID user) {
		return trading.ordersOf(new UserId(user));
	}

	@Operation(summary = "An order")
	@GetMapping("/{id}")
	OrderView get(@PathVariable UUID id) {
		return trading.find(id);
	}

	@Operation(summary = "Cancel an order that is waiting for approval")
	@PostMapping("/{id}/cancel")
	ResponseEntity<Void> cancel(@PathVariable UUID id, @RequestHeader("X-User-Id") UUID user) {
		trading.cancel(id, new UserId(user));
		return ResponseEntity.noContent().build();
	}
}

package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.approval.UserId;
import org.springframework.modulith.events.Externalized;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Events published by the trading module. */
public final class OrderEvents {

	/** The Kafka topic approved orders go to, keyed by the order's id. */
	public static final String TOPIC = "order-events";

	/** The subject type of the approval requests that orders open, as the approval engine keeps it. */
	public static final String ORDER_SUBJECT_TYPE = "trade-order";

	private OrderEvents() {
	}

	/** A trader placed an order. Its approval request, if it needs one, is already open. */
	public record OrderPlaced(UUID orderId, UserId trader) {
	}

	/**
	 * An order's status changed after it was placed: its approval ended (approved, rejected, expired or
	 * cancelled), or the exchange answered (executed or not). Published once per change.
	 */
	public record OrderStatusChanged(UUID orderId, UserId trader, OrderStatus status) {
	}

	/** An order was approved and goes to the exchange, with everything the exchange needs. */
	@Externalized(TOPIC + "::#{orderId()}")
	public record OrderApproved(UUID orderId, String symbol, OrderSide side, int quantity, BigDecimal price,
			Instant approvedAt) {
	}
}

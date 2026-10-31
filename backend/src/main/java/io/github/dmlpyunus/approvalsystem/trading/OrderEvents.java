package io.github.dmlpyunus.approvalsystem.trading;

import io.github.dmlpyunus.approvalsystem.approval.UserId;

import java.util.UUID;

/** Events published by the trading module. */
public final class OrderEvents {

	private OrderEvents() {
	}

	/** A trader placed an order. Its approval request, if it needs one, is already open. */
	public record OrderPlaced(UUID orderId, UserId trader) {
	}

	/** An order stopped waiting for approval: approved, rejected, expired or cancelled. Published once per order. */
	public record OrderSettled(UUID orderId, UserId trader, OrderStatus status) {
	}
}

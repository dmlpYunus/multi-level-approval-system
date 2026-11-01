package io.github.dmlpyunus.approvalsystem.trading;

/**
 * Where an order stands. It waits for approval, then either stops there (rejected, expired, cancelled) or,
 * once approved, goes to the exchange, which executes it or not.
 */
public enum OrderStatus {
	PENDING_APPROVAL, APPROVED, REJECTED, EXPIRED, CANCELLED, EXECUTED, FAILED
}

package io.github.dmlpyunus.approvalsystem.trading;

import java.util.UUID;

/** Thrown for an action on an order that is not waiting for approval, such as cancelling it. */
public class OrderNotPending extends RuntimeException {

	OrderNotPending(UUID id) {
		super("Order " + id + " is not waiting for approval");
	}
}

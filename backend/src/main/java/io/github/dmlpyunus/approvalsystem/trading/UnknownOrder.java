package io.github.dmlpyunus.approvalsystem.trading;

import java.util.UUID;

public class UnknownOrder extends RuntimeException {

	UnknownOrder(UUID id) {
		super("No order with id " + id);
	}
}

package io.github.dmlpyunus.approvalsystem.execution;

import java.time.Instant;
import java.util.UUID;

/** Events published by the execution module. */
public final class ExecutionEvents {

	private ExecutionEvents() {
	}

	/** The exchange executed the order; {@code exchangeReference} is the exchange's id for the execution. */
	public record OrderExecuted(UUID orderId, String exchangeReference, Instant at) {
	}

	/** The exchange refused the order, or could not be reached in any attempt. */
	public record OrderNotExecuted(UUID orderId, String reason, Instant at) {
	}
}

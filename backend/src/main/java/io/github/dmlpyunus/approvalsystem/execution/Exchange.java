package io.github.dmlpyunus.approvalsystem.execution;

import java.util.Optional;
import java.util.UUID;

/** Where orders are executed. */
interface Exchange {

	/**
	 * Sends {@code order} and returns the exchange's reference for its execution.
	 *
	 * @throws ExchangeRejected when the exchange refuses the order; trying again would not help
	 * @throws ExchangeUnavailable when no answer came; the order may be tried again
	 */
	String execute(ExchangeOrder order);

	/**
	 * What the exchange did with an order: the reference of its execution, or empty when it refused the order or
	 * never received it. Asked before giving up on an order whose answers never came, since an answer can be lost
	 * after the exchange executed the order.
	 *
	 * @throws ExchangeUnavailable when the exchange cannot be asked
	 */
	Optional<String> executionOf(UUID orderId);
}

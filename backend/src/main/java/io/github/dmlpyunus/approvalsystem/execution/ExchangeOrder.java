package io.github.dmlpyunus.approvalsystem.execution;

import java.math.BigDecimal;
import java.util.UUID;

/** An order as the exchange takes it. {@code orderId} doubles as the client order id the exchange deduplicates by. */
record ExchangeOrder(UUID orderId, String symbol, String side, int quantity, BigDecimal price) {

	/** The order as one line of the exchange's protocol: {@code NEW|orderId|symbol|side|quantity|price}. */
	String line() {
		return String.join("|", "NEW", orderId.toString(), symbol, side, Integer.toString(quantity), price.toPlainString());
	}
}

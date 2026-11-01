package io.github.dmlpyunus.approvalsystem.execution;

/** The exchange refused the order, for example for an unknown symbol. Sending it again would not help. */
class ExchangeRejected extends RuntimeException {

	ExchangeRejected(String reason) {
		super(reason);
	}
}

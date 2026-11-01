package io.github.dmlpyunus.approvalsystem.execution;

/** No answer came from the exchange. The order may or may not have arrived; sending it again is safe. */
class ExchangeUnavailable extends RuntimeException {

	ExchangeUnavailable(String message) {
		super(message);
	}

	ExchangeUnavailable(String message, Throwable cause) {
		super(message, cause);
	}
}

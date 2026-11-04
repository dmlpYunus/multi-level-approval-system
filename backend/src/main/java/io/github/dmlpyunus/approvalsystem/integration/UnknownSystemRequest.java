package io.github.dmlpyunus.approvalsystem.integration;

/** Thrown when a system asks after, or cancels, a request it did not send. */
public class UnknownSystemRequest extends RuntimeException {

	UnknownSystemRequest(String id) {
		super("No request with id " + id);
	}
}

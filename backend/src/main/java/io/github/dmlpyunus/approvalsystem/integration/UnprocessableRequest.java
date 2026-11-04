package io.github.dmlpyunus.approvalsystem.integration;

/**
 * Thrown when a request is well formed but cannot be opened: its requester is not an active user, or its level has
 * no policy.
 */
public class UnprocessableRequest extends RuntimeException {

	UnprocessableRequest(String message) {
		super(message);
	}
}

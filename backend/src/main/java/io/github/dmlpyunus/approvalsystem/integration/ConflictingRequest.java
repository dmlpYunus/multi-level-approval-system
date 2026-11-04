package io.github.dmlpyunus.approvalsystem.integration;

/** Thrown when a system sends an id it sent before, with other content: the id stays with the first request. */
public class ConflictingRequest extends RuntimeException {

	ConflictingRequest(String id) {
		super("The id " + id + " was sent before with other content");
	}
}

package io.github.dmlpyunus.approvalsystem.integration;

import java.util.UUID;

/** Thrown when an admin asks for a change to a system that is not there. */
public class UnknownSystem extends RuntimeException {

	UnknownSystem(UUID id) {
		super("No system with id " + id);
	}
}

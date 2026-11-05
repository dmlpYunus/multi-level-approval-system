package io.github.dmlpyunus.approvalsystem.identity;

import java.util.UUID;

/** Thrown when an admin asks for a change to a user who is not there. */
public class UnknownUser extends RuntimeException {

	UnknownUser(UUID id) {
		super("No user with id " + id);
	}
}

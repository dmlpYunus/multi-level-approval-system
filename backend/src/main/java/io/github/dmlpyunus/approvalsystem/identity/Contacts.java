package io.github.dmlpyunus.approvalsystem.identity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * How to reach the people who are to hear of something, for the module that tells them. Only users with an open
 * account are contacts: a closed user is never told anything.
 */
public interface Contacts {

	/** The user's contact details as they are now, or nothing for a user who is closed or unknown. */
	Optional<Contact> active(UUID id);

	/** Every admin with an open account. */
	List<Contact> activeAdmins();
}

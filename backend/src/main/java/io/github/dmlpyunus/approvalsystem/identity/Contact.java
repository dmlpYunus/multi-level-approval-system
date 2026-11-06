package io.github.dmlpyunus.approvalsystem.identity;

import java.util.UUID;

/** How to reach an open user: their name, and the e-mail address and the phone number they have now. */
public record Contact(UUID id, String displayName, String email, String phoneNumber) {

	static Contact of(AppUser user) {
		return new Contact(user.id().value(), user.displayName(), user.email(), user.phoneNumber());
	}
}

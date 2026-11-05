package io.github.dmlpyunus.approvalsystem.integration;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.net.URI;

/**
 * What an admin changes of a system: the name, the request type and the webhook address, with the limits of
 * {@link ConnectedSystem}. The code never changes, so a body has no place for it, and what a body says of it is not
 * read. Every part is given each time: a webhook address that is left out takes the system's webhook away.
 */
record SystemChange(
		@NotBlank @Size(max = ConnectedSystem.MAX_TEXT_LENGTH) @Pattern(regexp = ConnectedSystem.NO_NUL) String name,
		@NotBlank @Size(max = ConnectedSystem.MAX_TEXT_LENGTH) @Pattern(regexp = ConnectedSystem.NO_NUL)
		String requestType,
		URI webhookUrl) {
}

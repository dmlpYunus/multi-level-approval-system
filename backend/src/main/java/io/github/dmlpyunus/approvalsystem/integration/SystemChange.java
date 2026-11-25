package io.github.dmlpyunus.approvalsystem.integration;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.net.URI;

/**
 * What an admin changes of a system: the name, the request type in Turkish and in English, and the webhook address,
 * with the limits of {@link ConnectedSystem}: at least one of the two request types is given, and one that is left
 * out or blank is taken away. The code never changes, so a body has no place for it, and what a body says of it is not
 * read. Every part is given each time: a webhook address that is left out takes the system's webhook away.
 */
record SystemChange(
		@NotBlank @Size(max = ConnectedSystem.MAX_TEXT_LENGTH) @Pattern(regexp = ConnectedSystem.NO_NUL) String name,
		@Size(max = ConnectedSystem.MAX_TEXT_LENGTH) @Pattern(regexp = ConnectedSystem.NO_NUL) String requestTypeTr,
		@Size(max = ConnectedSystem.MAX_TEXT_LENGTH) @Pattern(regexp = ConnectedSystem.NO_NUL) String requestTypeEn,
		URI webhookUrl) {
}

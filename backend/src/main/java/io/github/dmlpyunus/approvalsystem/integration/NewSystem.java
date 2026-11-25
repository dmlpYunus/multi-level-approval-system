package io.github.dmlpyunus.approvalsystem.integration;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.net.URI;

/**
 * A system for an admin to connect, with the limits of {@link ConnectedSystem}. The request type is named in Turkish,
 * in English or both: that one is given is checked when the system is registered, as for a change. The code is what
 * the system's requests are filed under, and never changes. The webhook address is optional; that it is an http or
 * https address with a host and without a user name or a password is checked when the system is registered, as for a
 * change, so that there is one rule for both.
 */
record NewSystem(
		@NotBlank @Size(max = ConnectedSystem.MAX_TEXT_LENGTH) @Pattern(regexp = ConnectedSystem.NO_NUL) String name,
		@Size(max = ConnectedSystem.MAX_TEXT_LENGTH) @Pattern(regexp = ConnectedSystem.NO_NUL) String requestTypeTr,
		@Size(max = ConnectedSystem.MAX_TEXT_LENGTH) @Pattern(regexp = ConnectedSystem.NO_NUL) String requestTypeEn,
		@NotBlank @Pattern(regexp = ConnectedSystem.CODE_FORMAT) String code,
		URI webhookUrl) {
}

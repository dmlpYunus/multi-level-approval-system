package io.github.dmlpyunus.approvalsystem.integration;

import java.util.UUID;

/**
 * The connected system a call came from, once its key is accepted. Calls under {@code /api/requests} run as this
 * principal, with the role {@code SYSTEM}. The code is what the system's requests are filed under.
 */
public record SystemPrincipal(UUID id, String code) {
}

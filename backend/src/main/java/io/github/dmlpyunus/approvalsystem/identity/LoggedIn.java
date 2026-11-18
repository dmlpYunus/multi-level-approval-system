package io.github.dmlpyunus.approvalsystem.identity;

import java.util.UUID;

/**
 * A person logged in with their password and was given a token. A login that is refused publishes nothing. It is
 * published while the login is still being answered, so a module that does something about it does so on a thread of
 * its own: the login never waits for it, and never fails on it.
 */
public record LoggedIn(UUID userId, Role role) {
}

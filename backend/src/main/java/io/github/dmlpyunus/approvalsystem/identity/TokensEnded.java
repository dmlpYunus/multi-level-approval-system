package io.github.dmlpyunus.approvalsystem.identity;

import java.util.UUID;

/**
 * Published wherever a person's tokens stop counting, in the transaction of the change: when their account is closed,
 * when an admin resets their password or their code, and when they choose a password of their own (see
 * {@link ActiveAccountTokens}). Whatever holds something open with such a token, such as a live stream, ends it after
 * the change commits.
 *
 * @param userId the person whose tokens ended
 */
public record TokensEnded(UUID userId) {
}

package io.github.dmlpyunus.approvalsystem.audit;

import java.time.Instant;

/**
 * The result of walking the whole chain. {@code brokenAt} is the first entry that is missing, or whose hash no
 * longer matches its fields or its predecessor; null while the chain is intact. {@code lastHash} is the hash of
 * the last entry checked: written down elsewhere, it also reveals entries later cut from the end.
 */
public record ChainCheck(boolean intact, long entries, String lastHash, Long brokenAt, Instant checkedAt) {
}

/**
 * The audit trail: an append-only, hash-chained record of everything the approval engine did.
 * <p>
 * Each event of the engine is recorded inside the transaction that published it, so no change is committed
 * without its entry, and entries keep the order in which things happened. Every entry stores the hash of the
 * entry before it, so a changed, removed or reordered entry breaks the chain from there on; the database refuses
 * changes and removals as well. Admins can read the trail and have the whole chain checked.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Audit trail")
package io.github.dmlpyunus.approvalsystem.audit;

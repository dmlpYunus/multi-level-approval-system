/**
 * The audit trail: an append-only, hash-chained record of everything the approval engine did and of every change an
 * admin made.
 * <p>
 * Each event of the engine, and each change an admin makes to a user, a connected system or the rule of a level, is
 * recorded inside the transaction that published it, so no change is committed without its entry, and entries keep
 * the order in which things happened. The module that makes an admin's change publishes it as an
 * {@link io.github.dmlpyunus.approvalsystem.audit.AdminChange}; its entry, in the same chain, says who made it, when,
 * what it changed, and the values before and after, and never holds a password, a key or any other secret. Every entry
 * stores the hash of the entry before it, so a changed, removed or reordered entry breaks the chain from there on; the
 * database refuses changes and removals as well. The trail also records the account events of {@link
 * io.github.dmlpyunus.approvalsystem.audit.AccountEvent}: the first admin made from the environment, an admin recovered
 * from the server, a person's choice of a password, a linked phone and a locked code entry, none of them tied to a
 * request. Admins can read the trail and have the whole chain checked.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Audit trail")
package io.github.dmlpyunus.approvalsystem.audit;

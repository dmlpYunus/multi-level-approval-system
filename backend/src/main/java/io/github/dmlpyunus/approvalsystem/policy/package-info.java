/**
 * Severity levels and their policies: how many approvals each level needs, how long approvers have,
 * and whether a one-time code or SMS is required. Admins can edit them.
 * <p>
 * The levels that exist are the rows of the {@code severity_policy} table: the demo seeds levels 0 to 5. An admin
 * changes the rule of a level, never the levels themselves. Level 0 always passes without approval and stays as it is;
 * every other level asks for at least 1 approval, with a time limit from 1 minute to 24 hours. A new rule applies to
 * the requests made after it, because every request keeps a copy of the policy it was made under. A change asks for
 * the admin's one-time code, which is checked after everything else that could refuse it. Each change is published as
 * an {@link io.github.dmlpyunus.approvalsystem.audit.AdminChange}, which the audit trail records in the same
 * transaction, with the values before and after.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Severity policies")
package io.github.dmlpyunus.approvalsystem.policy;

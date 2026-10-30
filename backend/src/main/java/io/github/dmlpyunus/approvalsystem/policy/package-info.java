/**
 * Severity levels and their policies: how many approvals each level needs, how long approvers have,
 * and whether a one-time code or SMS is required. Admins can edit them.
 * <p>
 * The levels that exist are the rows of the {@code severity_policy} table: the demo seeds levels 0 to 5.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Severity policies")
package io.github.dmlpyunus.approvalsystem.policy;

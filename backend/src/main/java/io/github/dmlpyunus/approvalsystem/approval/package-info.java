/**
 * The generic approval engine.
 * <p>
 * Decides whether a request may run, based on its severity level and the policy for that level.
 * This module knows nothing about any business domain: callers identify what is being approved
 * with a {@link io.github.dmlpyunus.approvalsystem.approval.SubjectRef}.
 * The rules are documented in {@code docs/business-rules.md}.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Approval engine")
package io.github.dmlpyunus.approvalsystem.approval;

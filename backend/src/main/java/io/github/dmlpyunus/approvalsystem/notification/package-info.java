/**
 * Keeps people informed about what concerns them. Today these are live updates in the web app, over
 * server-sent events; email and SMS are planned.
 * <p>
 * A live message names what changed, a request or an order, and nothing more. The web app then loads it
 * through the API, so the visibility rules of {@code docs/business-rules.md} apply unchanged.
 * Open streams live in this instance's memory: several instances would need a shared channel to fan out.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Notifications")
package io.github.dmlpyunus.approvalsystem.notification;

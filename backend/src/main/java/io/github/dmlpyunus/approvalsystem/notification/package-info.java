/**
 * Keeps people informed about what concerns them: live updates in the web app, over server-sent events, and e-mail and
 * SMS messages, which are planned here and not yet sent.
 * <p>
 * A live message names what changed, a request or an order, and nothing more. The web app then loads it
 * through the API, so the visibility rules of {@code docs/business-rules.md} apply unchanged.
 * A requester hears that one of their requests was submitted or has closed, and not when someone decides on it: the
 * message names no request, and the web app loads their list again.
 * Open streams live in this instance's memory: several instances would need a shared channel to fan out.
 * <p>
 * Each person who must hear of a request gets one message for each channel they are told by, stored when the engine's
 * event is heard: the approvers of a new request, those who have not decided at half and at 90% of the time, every
 * other admin when an admin bypasses, and every admin when the quorum was reduced or nobody may approve. A message
 * keeps the facts, the request's type, title and deadline and the recipient's name and address as they were then, and
 * not the text. Only users with an open account are told, and only through a channel that has a sender or, with the
 * demo data, a test box. A message waits for its sender, or, where the channel has none, is kept for the test boxes.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Notifications")
package io.github.dmlpyunus.approvalsystem.notification;

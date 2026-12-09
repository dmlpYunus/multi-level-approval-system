/**
 * Users, their roles and approval levels, and the one-time codes that approvers and admins give with a decision, and
 * admins with a change that asks for one.
 * Tells the approval engine who may approve, and checks the codes it is given, and tells the module that sends messages
 * how to reach the people with an open account, admins included.
 * <p>
 * A code is an RFC 6238 code from a secret that the person's phone shares with the server. The secret is made here,
 * kept sealed by the {@code secrets} module, and never given back. The code of the current 30-second step is accepted,
 * and so is the code of the step before or after it; a person's code is accepted once, and a code that was used is
 * refused without counting against the person; five wrong codes in a row close code entry for that person for five
 * minutes, and each lock after it for twice as long as the one before, up to a day, until a code is accepted. Only an
 * approver who has linked a code is eligible for new requests. With the demo data every approver and admin has a code
 * that is ready, which its owner reads from {@code GET /api/auth/code/demo}: an endpoint that exists only then, and
 * shows a code the server accepts.
 * <p>
 * Without the demo data the first admin is created from the environment when there is no active admin, and people
 * begin with a one-time password. At their first login they choose a password of their own and, as approvers and
 * admins, link a phone: until they have, their token carries a {@code setup} claim instead of roles, and opens only
 * those steps. The demo data and real use never share a database: without the demo data a database that holds the
 * demo accounts is refused, and with it a database that is in real use is, before anything is seeded.
 * <p>
 * Admins add, change, close and reopen users, and without the demo data give a person a new one-time password or take
 * their linked phone away. Adding an approver or an admin, opening the closed account of one again, and both resets ask
 * for the admin's one-time code, which is checked after everything else that could refuse the change, so that a change
 * that is bound to fail neither uses it up nor counts it. Each change is published as an {@link
 * io.github.dmlpyunus.approvalsystem.audit.AdminChange}, which the audit trail records in the same transaction, with
 * the values before and after where there are some, and never a password or a key. Whoever changes a user locks them
 * first, and closing a user locks the active admins too, so that the system is never left without one. A token counts
 * only while its person has an open account and has not had their credentials changed since the token was issued: a
 * person who is closed, or whose password or code was reset, is out at their next call, and not when their token
 * expires. Every token carries the stamp of the credentials it was issued against, the moment of the last change that
 * ended tokens, and is refused when the person's stamp is another: a login that began before an admin's change was
 * committed, and signed its token after, is ended by it as well, and the token that a person's own password change
 * returns carries the new stamp. While the demo data is on, the accounts of the demo itself stay as shipped.
 * <p>
 * Each account event, the first admin, a recovered admin, a chosen password, a linked phone and a locked code entry, is
 * published as an {@link io.github.dmlpyunus.approvalsystem.audit.AccountEvent} and recorded the same way. An admin who
 * forgot their password and has no other admin to reset it is recovered by a command run on the server, which gives
 * them a new one-time password and ends their tokens: see {@code AdminRecovery}.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Identity")
package io.github.dmlpyunus.approvalsystem.identity;

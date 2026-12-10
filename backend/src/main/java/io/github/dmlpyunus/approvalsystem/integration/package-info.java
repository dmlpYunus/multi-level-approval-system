/**
 * Connected systems: systems that send requests to the gate over HTTP with a key of their own, and learn the outcome.
 * <p>
 * A system is registered once, and its key and its webhook signing secret are shown that one time. The database
 * keeps only the SHA-256 hash of the key, and the secret encrypted by the {@code secrets} module. The key is
 * accepted under {@code /api/requests} and nowhere else; a user's token is not accepted there, and a closed
 * system's key is refused on every call.
 * <p>
 * Admins connect systems, change their name, request type and webhook address, give them a new key and a new secret
 * together, close them and open them again. Connecting a system and giving it a new key ask for the admin's one-time
 * code, which is checked after everything else that could refuse the change. The code a system's requests are filed
 * under never changes, and a closed system keeps it. Each change is published as an
 * {@link io.github.dmlpyunus.approvalsystem.audit.AdminChange}, which the audit trail records in the same transaction,
 * with the values before and after where there are some, and never a key, the hash of one or a secret. Whoever changes
 * a system locks it first, so admins who change the same one take turns and the trail shows what each replaced. A
 * webhook goes to the address, and is signed with the secret, that the system has when it is sent, so a delivery that
 * is handed over again after a change or a new key follows it. While the demo data is on, the two systems of the demo
 * itself stay as shipped.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Connected systems")
package io.github.dmlpyunus.approvalsystem.integration;

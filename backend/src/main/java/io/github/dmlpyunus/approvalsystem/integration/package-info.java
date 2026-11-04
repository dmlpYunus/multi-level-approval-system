/**
 * Connected systems: systems that send requests to the gate over HTTP with a key of their own, and learn the outcome.
 * <p>
 * A system is registered once, and its key and its webhook signing secret are shown that one time. The database
 * keeps only the SHA-256 hash of the key, and the secret encrypted by the {@code secrets} module. The key is
 * accepted under {@code /api/requests} and nowhere else; a user's token is not accepted there, and a closed
 * system's key is refused on every call.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Connected systems")
package io.github.dmlpyunus.approvalsystem.integration;

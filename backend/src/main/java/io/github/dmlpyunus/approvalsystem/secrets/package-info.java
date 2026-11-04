/**
 * Keeps the secrets the application must read back, the webhook signing secrets of connected systems and the
 * one-time code secrets of people, encrypted in the database.
 * <p>
 * {@link io.github.dmlpyunus.approvalsystem.secrets.SecretCipher} seals a secret with AES-GCM under the key in
 * {@code ENCRYPTION_KEY} and opens it again; a value that was changed, or sealed under another key, is refused.
 * The development key in application.yml is public, so it is accepted only while the demo data is on. Changing the
 * key makes every value sealed under the old one unreadable.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Secrets")
package io.github.dmlpyunus.approvalsystem.secrets;

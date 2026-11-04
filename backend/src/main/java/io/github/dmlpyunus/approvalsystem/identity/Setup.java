package io.github.dmlpyunus.approvalsystem.identity;

/**
 * The step of their first login that a person still has to take. A person with a step to take gets a token that opens
 * the setup endpoints and nothing else, and is told which step is next; a person with none gets their roles.
 */
enum Setup {

	/** Choose a password of their own, to replace the one-time password they were given. */
	PASSWORD,

	/** Link a phone: take the setup key into an authenticator app and give a code from it. */
	CODE
}

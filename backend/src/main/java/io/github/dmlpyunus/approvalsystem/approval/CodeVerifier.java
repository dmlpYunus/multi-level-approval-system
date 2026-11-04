package io.github.dmlpyunus.approvalsystem.approval;

/**
 * Checks the one-time code a person gives with a decision. Implemented outside the engine, for example by the
 * identity module.
 */
public interface CodeVerifier {

	/**
	 * Checks the code a person gave. A wrong code is counted against the person, and a right one is used up, even when
	 * the caller's transaction rolls back afterwards: the check is made in a transaction of its own. A right code that
	 * was used before is refused, but it is not a wrong one and is not counted.
	 */
	CodeVerdict verify(UserId user, String code);
}

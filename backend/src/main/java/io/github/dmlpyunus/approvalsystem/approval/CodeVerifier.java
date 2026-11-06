package io.github.dmlpyunus.approvalsystem.approval;

/**
 * Checks the one-time code a person gives with a decision. Implemented outside the engine, for example by the
 * identity module.
 */
public interface CodeVerifier {

	/**
	 * The most characters a code may be given in: six digits and the whitespace that a person or an app puts around
	 * them and between them fit many times over. A body with a longer code is refused before anything is checked.
	 */
	int MAX_CODE_LENGTH = 32;

	/**
	 * Checks the code a person gave. A wrong code is counted against the person, and a right one is used up, even when
	 * the caller's transaction rolls back afterwards: the check is made in a transaction of its own. A right code that
	 * was used before is told as used ({@link CodeVerdict#USED}): it is not a wrong one and is not counted.
	 */
	CodeVerdict verify(UserId user, String code);
}

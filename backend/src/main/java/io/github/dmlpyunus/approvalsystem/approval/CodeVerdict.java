package io.github.dmlpyunus.approvalsystem.approval;

/** What checking a one-time code found. */
public enum CodeVerdict {

	/** The code is right and has not been used: it counts now, and cannot count again. */
	ACCEPTED,
	/** The person has no linked code, or the code is wrong or not six digits. */
	REFUSED,
	/**
	 * The code is right, but it was used already, or a later one was: it cannot count. Nobody was guessing, so it is not
	 * counted as a wrong one, and the next code is the one to give.
	 */
	USED,
	/** Too many wrong codes in a row: code entry is closed for the person for a while, right codes too. */
	LOCKED
}

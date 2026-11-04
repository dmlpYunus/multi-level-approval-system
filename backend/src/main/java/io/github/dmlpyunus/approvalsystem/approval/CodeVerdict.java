package io.github.dmlpyunus.approvalsystem.approval;

/** What checking a one-time code found. */
public enum CodeVerdict {

	/** The code is right and has not been used: it counts now, and cannot count again. */
	ACCEPTED,
	/** The person has no linked code, or the code is wrong, not six digits, or already used. */
	REFUSED,
	/** Too many wrong codes in a row: code entry is closed for the person for a while, right codes too. */
	LOCKED
}

package io.github.dmlpyunus.approvalsystem.policy;

/** Thrown for a severity level that has no policy. */
public class UnknownLevel extends RuntimeException {

	UnknownLevel(int level) {
		super("No policy for severity level " + level);
	}
}

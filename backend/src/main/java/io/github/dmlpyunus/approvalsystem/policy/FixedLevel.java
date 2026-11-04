package io.github.dmlpyunus.approvalsystem.policy;

/** Thrown when an admin changes level 0, which always passes without approval. */
public class FixedLevel extends RuntimeException {

	FixedLevel() {
		super("Level 0 always passes without approval.");
	}
}

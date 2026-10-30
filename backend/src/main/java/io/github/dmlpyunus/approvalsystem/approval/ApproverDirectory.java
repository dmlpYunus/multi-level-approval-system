package io.github.dmlpyunus.approvalsystem.approval;

import java.util.Set;

/** Tells the engine who may approve. Implemented outside the engine, for example by the identity module. */
public interface ApproverDirectory {

	/** Active approvers whose approval level is at least {@code level}. */
	Set<UserId> approversAtOrAbove(int level);
}

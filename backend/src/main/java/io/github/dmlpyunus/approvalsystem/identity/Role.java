package io.github.dmlpyunus.approvalsystem.identity;

public enum Role {
	TRADER, REQUESTER, APPROVER, ADMIN;

	/** Whether a person of this role gives a one-time code with their decisions, and so links a phone. */
	boolean givesCodes() {
		return this == APPROVER || this == ADMIN;
	}
}

package io.github.dmlpyunus.approvalsystem.approval;

import java.util.Objects;
import java.util.UUID;

/** Identifies a person: a requester, an approver or an admin. */
public record UserId(UUID value) {

	public UserId {
		Objects.requireNonNull(value, "value");
	}

	public static UserId random() {
		return new UserId(UUID.randomUUID());
	}
}

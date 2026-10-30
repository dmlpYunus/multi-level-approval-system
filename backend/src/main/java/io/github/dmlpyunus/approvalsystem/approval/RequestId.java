package io.github.dmlpyunus.approvalsystem.approval;

import java.util.Objects;
import java.util.UUID;

/** Identifies an approval request. */
public record RequestId(UUID value) {

	public RequestId {
		Objects.requireNonNull(value, "value");
	}

	public static RequestId random() {
		return new RequestId(UUID.randomUUID());
	}
}

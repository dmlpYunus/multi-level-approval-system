package io.github.dmlpyunus.approvalsystem.approval;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import java.time.Instant;

/** One approver's final word on one request, with an optional reason. */
@Embeddable
public record Decision(@Enumerated(EnumType.STRING) Verdict verdict, Instant decidedAt, String reason) {

	/** The longest reason an approver may give. */
	public static final int MAX_REASON_LENGTH = 500;

	public enum Verdict {
		APPROVE, REJECT
	}

	static Decision of(Verdict verdict, Instant decidedAt, String reason) {
		String trimmed = reason == null || reason.isBlank() ? null : reason.strip();
		if (trimmed != null && trimmed.length() > MAX_REASON_LENGTH) {
			throw new IllegalArgumentException("A reason has at most " + MAX_REASON_LENGTH + " characters");
		}
		return new Decision(verdict, decidedAt, trimmed);
	}
}

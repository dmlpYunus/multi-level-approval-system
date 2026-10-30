package io.github.dmlpyunus.approvalsystem.approval;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import java.time.Instant;

/** One approver's final word on one request. */
@Embeddable
record Decision(@Enumerated(EnumType.STRING) Verdict verdict, Instant decidedAt) {

	enum Verdict {
		APPROVE, REJECT
	}
}

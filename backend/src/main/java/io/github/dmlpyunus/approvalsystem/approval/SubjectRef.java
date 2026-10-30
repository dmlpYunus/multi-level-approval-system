package io.github.dmlpyunus.approvalsystem.approval;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * Points to the thing that needs approval, in the caller's own terms,
 * for example {@code ("trade-order", "42")}. The engine never interprets it.
 */
@Embeddable
public record SubjectRef(@Column(name = "subject_type") String type, @Column(name = "subject_id") String id) {

	public SubjectRef {
		if (type == null || type.isBlank()) {
			throw new IllegalArgumentException("type must not be blank");
		}
		if (id == null || id.isBlank()) {
			throw new IllegalArgumentException("id must not be blank");
		}
	}

	public static SubjectRef of(String type, String id) {
		return new SubjectRef(type, id);
	}
}

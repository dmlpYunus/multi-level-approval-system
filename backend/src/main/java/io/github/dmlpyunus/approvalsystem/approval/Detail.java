package io.github.dmlpyunus.approvalsystem.approval;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * One labelled line about a request, such as {@code ("Amount", "60000.00")}, as its sender wrote it.
 * The engine keeps the lines in the order given and never interprets them.
 */
@Embeddable
public record Detail(@Column(name = "detail_label") String label, @Column(name = "detail_value") String value) {

	/** The longest label. */
	public static final int MAX_LABEL_LENGTH = 40;

	/** The longest value. */
	public static final int MAX_VALUE_LENGTH = 200;

	/** The most details one request may carry. */
	public static final int MAX_DETAILS = 12;

	public Detail {
		if (label == null || label.isBlank()) {
			throw new IllegalArgumentException("A detail needs a label");
		}
		if (label.length() > MAX_LABEL_LENGTH) {
			throw new IllegalArgumentException("A label has at most " + MAX_LABEL_LENGTH + " characters");
		}
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("A detail needs a value");
		}
		if (value.length() > MAX_VALUE_LENGTH) {
			throw new IllegalArgumentException("A value has at most " + MAX_VALUE_LENGTH + " characters");
		}
	}
}

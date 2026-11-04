package io.github.dmlpyunus.approvalsystem.integration;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalRequest;
import io.github.dmlpyunus.approvalsystem.approval.Detail;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * A request as a connected system sends it. The {@code id} is the system's own and is part of the URL the request is
 * read and cancelled at: up to 100 letters, digits and {@code . _ : -}, the first a letter or a digit, so that it is
 * never a dot segment such as {@code ..}. The {@code level} is the system's to decide, as the trading demo decides it
 * from an amount. {@code requestedBy} is the username of the person the request is for. The {@code details} are
 * labelled lines, kept in the order sent and optional; a title and the lines have the limits the engine keeps. None of
 * the text has a NUL character: JSON allows it and PostgreSQL's TEXT does not.
 */
public record NewRequest(
		@NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._:-]{0,99}") String id,
		@NotNull @Min(0) Integer level,
		@NotBlank @Pattern(regexp = NO_NUL) String requestedBy,
		@NotBlank @Size(max = ApprovalRequest.MAX_TITLE_LENGTH) @Pattern(regexp = NO_NUL) String title,
		@Size(max = Detail.MAX_DETAILS) Map<
				@NotBlank @Size(max = Detail.MAX_LABEL_LENGTH) @Pattern(regexp = NO_NUL) String,
				@NotBlank @Size(max = Detail.MAX_VALUE_LENGTH) @Pattern(regexp = NO_NUL) String> details) {

	/** Text without the NUL character. */
	private static final String NO_NUL = "[^\\x00]*";
}

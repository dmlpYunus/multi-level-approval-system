package io.github.dmlpyunus.approvalsystem.integration;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalRequest;
import io.github.dmlpyunus.approvalsystem.approval.Detail;
import io.swagger.v3.oas.annotations.media.Schema;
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
 * labelled lines, kept in the order sent and optional; a title and the lines have the limits the engine keeps, and the
 * API docs show them. None of the text has a NUL character: JSON allows it and PostgreSQL's TEXT does not.
 * <p>
 * The title is {@code @Size(min = 1)} as well as {@code @NotBlank}: the docs read the minimum from the first, and show
 * 0 when there is only a maximum.
 */
public record NewRequest(
		@Schema(description = "The system's own id for the request, unique among its requests. 1 to 100 letters, "
				+ "digits and . _ : -, the first a letter or a digit. It is part of the URL the request is read and "
				+ "cancelled at.")
		@NotBlank @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._:-]{0,99}") String id,
		@Schema(description = "How much approval the request needs, which the system decides: 0 is approved at once, "
				+ "and a level that has no policy is refused with 422.")
		@NotNull @Min(0) Integer level,
		@Schema(description = "The username of the active user the request is for. Anyone else is refused with 422.")
		@NotBlank @Pattern(regexp = NO_NUL) String requestedBy,
		@Schema(description = "What approvers read first, 1 to " + ApprovalRequest.MAX_TITLE_LENGTH + " characters.")
		@NotBlank @Size(min = 1, max = ApprovalRequest.MAX_TITLE_LENGTH) @Pattern(regexp = NO_NUL) String title,
		@Schema(description = "Labelled lines under the title, kept in the order sent. Optional. At most "
				+ Detail.MAX_DETAILS + " lines; a label has 1 to " + Detail.MAX_LABEL_LENGTH + " characters and a "
				+ "value 1 to " + Detail.MAX_VALUE_LENGTH + ", both text and not blank.",
				maxProperties = Detail.MAX_DETAILS)
		@Size(max = Detail.MAX_DETAILS) Map<
				@NotBlank @Size(max = Detail.MAX_LABEL_LENGTH) @Pattern(regexp = NO_NUL) String,
				@NotBlank @Size(max = Detail.MAX_VALUE_LENGTH) @Pattern(regexp = NO_NUL) String> details) {

	/** Text without the NUL character. */
	private static final String NO_NUL = "[^\\x00]*";
}

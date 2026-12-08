package io.github.dmlpyunus.approvalsystem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

class ApiExceptionHandlerTest {

	private final ApiExceptionHandler handler = new ApiExceptionHandler();

	@Test
	void theAppsOwnSentenceIsTheDetail() {
		IllegalArgumentException e = catchThrowableOfType(IllegalArgumentException.class,
				() -> new SubjectRef(" ", "x"));

		ProblemDetail problem = handler.invalidInput(e);

		assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
		assertThat(problem.getDetail()).isEqualTo("type must not be blank");
	}

	@Test
	void aLibrarysSentenceIsNot() {
		IllegalArgumentException e = catchThrowableOfType(IllegalArgumentException.class,
				() -> UUID.fromString("x"));

		ProblemDetail problem = handler.invalidInput(e);

		assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
		assertThat(problem.getDetail()).isEqualTo(ApiExceptionHandler.INVALID_INPUT);
	}
}

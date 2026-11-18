package io.github.dmlpyunus.approvalsystem;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalRuleViolation;
import io.github.dmlpyunus.approvalsystem.approval.UnknownApprovalRequest;
import io.github.dmlpyunus.approvalsystem.identity.SetupRefused;
import io.github.dmlpyunus.approvalsystem.identity.UnknownUser;
import io.github.dmlpyunus.approvalsystem.identity.UserRefused;
import io.github.dmlpyunus.approvalsystem.integration.ConflictingRequest;
import io.github.dmlpyunus.approvalsystem.integration.NoSampleToSend;
import io.github.dmlpyunus.approvalsystem.integration.SystemRefused;
import io.github.dmlpyunus.approvalsystem.integration.UnknownSystem;
import io.github.dmlpyunus.approvalsystem.integration.UnknownSystemRequest;
import io.github.dmlpyunus.approvalsystem.integration.UnprocessableRequest;
import io.github.dmlpyunus.approvalsystem.policy.FixedLevel;
import io.github.dmlpyunus.approvalsystem.policy.UnknownLevel;
import io.github.dmlpyunus.approvalsystem.trading.OrderNotPending;
import io.github.dmlpyunus.approvalsystem.trading.UnknownOrder;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns business rule violations into RFC 9457 problem responses. The engine's carry the name of the rule in
 * {@code violation}, and the refusals of users, setup steps and systems carry theirs in {@code reason}: a client words
 * each one itself, and does not read the English of the detail.
 */
@RestControllerAdvice
class ApiExceptionHandler {

	@ExceptionHandler
	ProblemDetail ruleViolation(ApprovalRuleViolation e) {
		HttpStatus status = switch (e.violation()) {
			case NOT_ELIGIBLE, OWN_REQUEST, NOT_REQUESTER, CODE_REFUSED, CODE_USED -> HttpStatus.FORBIDDEN;
			case NOT_PENDING, DEADLINE_PASSED, ALREADY_DECIDED -> HttpStatus.CONFLICT;
			case REASON_REQUIRED -> HttpStatus.BAD_REQUEST;
			case CODE_LOCKED -> HttpStatus.TOO_MANY_REQUESTS;
		};
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, e.getMessage());
		problem.setProperty("violation", e.violation().name());
		return problem;
	}

	@ExceptionHandler
	ProblemDetail setupRefused(SetupRefused e) {
		HttpStatus status = switch (e.reason()) {
			case NO_ACCOUNT -> HttpStatus.UNAUTHORIZED;
			case WRONG_PASSWORD, CODE_REFUSED, CODE_USED -> HttpStatus.FORBIDDEN;
			case DEMO_DATA, CODE_LINKED, CODE_NOT_FOR_ROLE, CODE_SETUP_RACE -> HttpStatus.CONFLICT;
			case CODE_LOCKED -> HttpStatus.TOO_MANY_REQUESTS;
		};
		return refusal(status, e.getMessage(), e.reason());
	}

	@ExceptionHandler
	ProblemDetail userRefused(UserRefused e) {
		return refusal(HttpStatus.CONFLICT, e.getMessage(), e.reason());
	}

	@ExceptionHandler
	ProblemDetail systemRefused(SystemRefused e) {
		return refusal(HttpStatus.CONFLICT, e.getMessage(), e.reason());
	}

	@ExceptionHandler
	ProblemDetail notPending(OrderNotPending e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
	}

	@ExceptionHandler({ UnknownApprovalRequest.class, UnknownOrder.class, UnknownSystemRequest.class,
			UnknownLevel.class, UnknownUser.class, UnknownSystem.class })
	ProblemDetail notFound(RuntimeException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
	}

	@ExceptionHandler
	ProblemDetail conflictingRequest(ConflictingRequest e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
	}

	@ExceptionHandler
	ProblemDetail noSampleToSend(NoSampleToSend e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
	}

	@ExceptionHandler
	ProblemDetail fixedLevel(FixedLevel e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
	}

	@ExceptionHandler
	ProblemDetail unprocessableRequest(UnprocessableRequest e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage());
	}

	@ExceptionHandler
	ProblemDetail invalidInput(IllegalArgumentException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
	}

	@ExceptionHandler
	ProblemDetail concurrentChange(ObjectOptimisticLockingFailureException e) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
				"Someone else changed this at the same moment. Reload and try again.");
	}

	/** A refusal that names its reason, as the constant of the enum that the exception holds. */
	private static ProblemDetail refusal(HttpStatus status, String detail, Enum<?> reason) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setProperty("reason", reason.name());
		return problem;
	}
}

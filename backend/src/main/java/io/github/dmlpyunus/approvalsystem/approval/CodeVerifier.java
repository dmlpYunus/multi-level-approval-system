package io.github.dmlpyunus.approvalsystem.approval;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalRuleViolation.Violation;

import java.time.Instant;
import java.util.Optional;

/**
 * Checks the one-time code a person gives with a decision, or an admin with a change that asks for it. Implemented
 * outside the engine, for example by the identity module.
 */
public interface CodeVerifier {

	/**
	 * The most characters a code may be given in: six digits and the whitespace that a person or an app puts around
	 * them and between them fit many times over. A body or a header with a longer code is refused before anything is
	 * checked.
	 */
	int MAX_CODE_LENGTH = 32;

	/**
	 * The header an admin's change carries the admin's code in, where the body is the thing that changes or there is
	 * none: adding an approver or an admin, opening the account of one again, a reset, a rule, a system, a system's
	 * key, or opening a closed system again.
	 */
	String HEADER = "X-One-Time-Code";

	/**
	 * What the API document says of {@link #HEADER} in each operation that reads it, so that they all say it alike: the
	 * bound, the refusals of a code, and that every other refusal comes first.
	 */
	String HEADER_DESCRIPTION = "The admin's one-time code goes in the X-One-Time-Code header, of at most 32 "
			+ "characters (400 otherwise). Without it, or with a code that is wrong, the answer is 403 with the violation "
			+ "CODE_REFUSED; with a code that was used before, 403 with CODE_USED: the next code is needed. After too many "
			+ "wrong codes in a row, code entry is closed for a while: 429 with CODE_LOCKED, to the right code too, and "
			+ "lockedUntil, an instant, says when it opens again. Every other refusal comes before the code is checked, so "
			+ "the code is neither used up nor counted for it.";

	/**
	 * Checks the code a person gave. A wrong code is counted against the person, and a right one is used up, even when
	 * the caller's transaction rolls back afterwards: the check is made in a transaction of its own. A right code that
	 * was used before is told as used ({@link CodeVerdict#USED}): it is not a wrong one and is not counted.
	 */
	CodeVerdict verify(UserId user, String code);

	/**
	 * Until when code entry is closed for {@code user}: empty while it is open, and from a verifier that does not keep
	 * it. Asked once {@link #verify} has answered {@link CodeVerdict#LOCKED}, so that the refusal tells the person when
	 * to try again: a lock lasts from five minutes up to a day.
	 */
	default Optional<Instant> lockedUntil(UserId user) {
		return Optional.empty();
	}

	/**
	 * Fails unless {@code codes} accepts the code that {@code person} gave. A code that is missing or wrong fails with
	 * {@link Violation#CODE_REFUSED}, a right one that was used before with {@link Violation#CODE_USED}, and one given
	 * while code entry is closed with {@link Violation#CODE_LOCKED}, which carries the moment it opens again where
	 * {@link #lockedUntil} knows it. A missing or blank code is no attempt, and is not counted; any other is checked by
	 * {@link #verify}, in its transaction of its own.
	 * <p>
	 * Static, and not a default method: a default method runs on the object behind the proxy of a Spring bean, and its
	 * call to {@code verify} would not pass the proxy, nor open the transaction that keeps a wrong code counted.
	 */
	static void requireAccepted(CodeVerifier codes, UserId person, String code) {
		// no code is no attempt: the verifier counts the codes it is given, and this one was not given
		if (code == null || code.isBlank()) {
			throw new ApprovalRuleViolation(Violation.CODE_REFUSED, "A one-time code is required");
		}
		CodeVerdict verdict = codes.verify(person, code);
		if (verdict == CodeVerdict.LOCKED) {
			throw new ApprovalRuleViolation(Violation.CODE_LOCKED,
					"Too many wrong one-time codes in a row: code entry is closed for a while",
					codes.lockedUntil(person).orElse(null));
		}
		if (verdict == CodeVerdict.USED) {
			throw new ApprovalRuleViolation(Violation.CODE_USED,
					"The one-time code was used already: the next one is needed");
		}
		if (verdict != CodeVerdict.ACCEPTED) {
			throw new ApprovalRuleViolation(Violation.CODE_REFUSED, "The one-time code was not accepted");
		}
	}
}

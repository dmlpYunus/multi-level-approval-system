package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.approval.CodeVerdict;
import io.github.dmlpyunus.approvalsystem.approval.CodeVerifier;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.secrets.SecretCipher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * The one-time codes of people: RFC 6238 codes from a secret that the person's phone shares with the server, checked
 * with a tolerance for a clock that is a step off, never accepted twice, and closed for five minutes after five wrong
 * ones in a row. Secrets are made here and kept sealed. Nothing in this class logs a secret or a code.
 */
@Service
@Transactional(readOnly = true)
class OneTimeCodes implements CodeVerifier {

	/** 160 bits: the length RFC 4226 recommends for a secret, and the size of a SHA-1 hash. */
	private static final int SECRET_BYTES = 20;

	/** The code of this many steps before or after the current one is accepted too, for a phone whose clock is off. */
	private static final int TOLERANCE_STEPS = 1;

	private final UserCodeRepository codes;
	private final SecretCipher cipher;
	private final Clock clock;
	private final boolean demo;
	private final SecureRandom random = new SecureRandom();

	OneTimeCodes(UserCodeRepository codes, SecretCipher cipher, Clock clock,
			@Value("${app.demo.enabled}") boolean demo) {
		this.codes = codes;
		this.cipher = cipher;
		this.clock = clock;
		this.demo = demo;
	}

	/**
	 * Checks the code a person gave. A person without a linked code is refused, and a person whose code entry is
	 * closed is told so, whatever they give. Otherwise the code is right when it is the code of the current step, or of
	 * one step before or after, and later than the last one the person used; a right code is used up. Anything else,
	 * also a code that is not six ASCII digits, is a wrong one, and the fifth in a row closes code entry for five
	 * minutes.
	 * <p>
	 * The check runs in a transaction of its own, so what it records stays when the caller's transaction rolls back: a
	 * wrong code is not forgiven because the decision it came with failed, and a right one cannot be tried again. The
	 * new transaction starts only when the call comes through the Spring bean from another bean, as the engine's does.
	 */
	@Override
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public CodeVerdict verify(UserId user, String given) {
		Instant now = clock.instant();
		// The row stays locked until this transaction ends, so two attempts at the same moment are checked one after
		// the other: the second sees what the first made of the code
		Optional<UserCode> found = codes.findForUpdateByUserId(user.value()).filter(UserCode::linked);
		if (found.isEmpty()) {
			return CodeVerdict.REFUSED;
		}
		UserCode code = found.get();
		if (code.lockedAt(now)) {
			return CodeVerdict.LOCKED;
		}
		Optional<Long> step = acceptedStep(code, given, now);
		if (step.isPresent()) {
			code.accepted(step.get());
			return CodeVerdict.ACCEPTED;
		}
		return code.refused(now) ? CodeVerdict.LOCKED : CodeVerdict.REFUSED;
	}

	/**
	 * The step whose code {@code given} is, among the steps that count now and are later than the last one used. Every
	 * step is compared in constant time and none is skipped once another matched, so the time taken tells nothing about
	 * the code. A code that is the code of more than one step, which happens one time in a million, uses up the latest.
	 */
	private Optional<Long> acceptedStep(UserCode code, String given, Instant now) {
		if (!isSixDigits(given)) {
			return Optional.empty();
		}
		byte[] secret = secretOf(code);
		long current = Totp.stepAt(now);
		Long accepted = null;
		for (long step = current - TOLERANCE_STEPS; step <= current + TOLERANCE_STEPS; step++) {
			boolean same = sameDigits(Totp.code(secret, step), given);
			if (same && code.allows(step)) {
				accepted = step;
			}
		}
		return Optional.ofNullable(accepted);
	}

	/** ASCII digits only: {@code Character.isDigit} would take the digits of other scripts too. */
	private static boolean isSixDigits(String given) {
		return given != null && given.length() == Totp.DIGITS && given.chars().allMatch(c -> c >= '0' && c <= '9');
	}

	private static boolean sameDigits(String expected, String given) {
		return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
				given.getBytes(StandardCharsets.US_ASCII));
	}

	private byte[] secretOf(UserCode code) {
		return Base32.decode(cipher.decrypt(code.sealedSecret()));
	}

	/**
	 * Gives a person a code that is linked at once, from a random secret that nobody is shown: the demo people have no
	 * phone to link, and neither have the people an admin adds in the demo. A code the person had is replaced.
	 */
	@Transactional
	void linkNow(UserId user) {
		byte[] secret = new byte[SECRET_BYTES];
		random.nextBytes(secret);
		codes.save(UserCode.linked(user, cipher.encrypt(Base32.encode(secret)), clock.instant()));
	}

	/** Whether the person has a linked code. A setup that waits for its first code is not one. */
	boolean linked(UserId user) {
		return codes.existsByUserIdAndLinkedAtIsNotNull(user.value());
	}

	/** Removes the code of a person, linked or not. Nothing happens for a person who has none. */
	@Transactional
	void reset(UserId user) {
		codes.deleteById(user.value());
	}

	/**
	 * The code the person's phone shows now, for the demo, where the screen shows it beside the field. Empty without
	 * the demo data, and for a person without a linked code.
	 */
	Optional<String> demoCode(UserId user) {
		if (!demo) {
			return Optional.empty();
		}
		return codes.findById(user.value())
			.filter(UserCode::linked)
			.map(code -> Totp.code(secretOf(code), Totp.stepAt(clock.instant())));
	}
}

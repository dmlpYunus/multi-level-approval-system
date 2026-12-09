package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.approval.CodeVerdict;
import io.github.dmlpyunus.approvalsystem.approval.CodeVerifier;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.audit.AccountEvent;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Target;
import io.github.dmlpyunus.approvalsystem.audit.AuditAction;
import io.github.dmlpyunus.approvalsystem.identity.SetupRefused.Reason;
import io.github.dmlpyunus.approvalsystem.secrets.SecretCipher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The one-time codes of people: RFC 6238 codes from a secret that the person's phone shares with the server, checked
 * with a tolerance for a clock that is a step off, never accepted twice, and closed after five wrong ones in a row, for
 * five minutes, and for twice as long each time again, up to a day. Secrets are made here and kept sealed; a person
 * links their phone by taking the secret of a setup into an app and giving the first code from it. Nothing in this
 * class logs a secret or a code.
 */
@Service
@Transactional(readOnly = true)
class OneTimeCodes implements CodeVerifier {

	/** 160 bits: the length RFC 4226 recommends for a secret, and the size of a SHA-1 hash. */
	private static final int SECRET_BYTES = 20;

	/** The code of this many steps before or after the current one is accepted too, for a phone whose clock is off. */
	private static final int TOLERANCE_STEPS = 1;

	private final UserCodeRepository codes;
	private final AppUserRepository users;
	private final ApplicationEventPublisher events;
	private final SecretCipher cipher;
	private final Clock clock;
	private final boolean demo;
	private final SecureRandom random = new SecureRandom();

	OneTimeCodes(UserCodeRepository codes, AppUserRepository users, ApplicationEventPublisher events,
			SecretCipher cipher, Clock clock, @Value("${app.demo.enabled}") boolean demo) {
		this.codes = codes;
		this.users = users;
		this.events = events;
		this.cipher = cipher;
		this.clock = clock;
		this.demo = demo;
	}

	/**
	 * Checks the code a person gave, which may have whitespace around its digits or between them, such as
	 * {@code 482 913} (see {@link Totp#typedCode}). A person without a linked code is refused, and a person whose code
	 * entry is closed is told so, whatever they give. Otherwise the code is right when it is the code of the current
	 * step, or of one step before or after, and later than the last one the person used; a right code is used up. A
	 * right code that was used already, or is older than the last one used, is told as used: nobody was guessing, so
	 * trying it again does not count. Anything else, also something that is not six ASCII digits once the whitespace is
	 * left out, is a wrong one, and the fifth in a row closes code entry for five
	 * minutes, or for twice as long as the lock before it, up to a day.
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
		return codes.findForUpdateByUserId(user.value())
			.filter(UserCode::linked)
			.map(code -> check(user, code, given, now))
			.orElse(CodeVerdict.REFUSED);
	}

	/** Until when the person's code entry is closed: empty while it is open, and for a person without a code. */
	@Override
	public Optional<Instant> lockedUntil(UserId user) {
		Instant now = clock.instant();
		return codes.findById(user.value()).filter(code -> code.lockedAt(now)).map(UserCode::lockedUntil);
	}

	/**
	 * Checks the first code of a setup that waits for one, and links the person's phone when it is accepted. The code
	 * is read and checked as {@link #verify} does, with the same tolerance for a clock that is a step off, the same
	 * refusal of a code that was used, and the same five wrong codes in a row that close code entry, so a phone is
	 * not linked by a guess. A person with no setup waiting, or with a linked code already, is refused whatever they
	 * give: there is nothing to confirm, and nothing is counted.
	 * <p>
	 * Like {@link #verify} it runs in a transaction of its own, so that a wrong code stays counted whatever becomes of
	 * the caller's transaction, and is reached through the Spring bean from another bean.
	 *
	 * @return {@code ACCEPTED} when the code was right and the phone is linked now
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	CodeVerdict confirm(UserId user, String given) {
		Instant now = clock.instant();
		Optional<UserCode> waiting = codes.findForUpdateByUserId(user.value()).filter(code -> !code.linked());
		if (waiting.isEmpty()) {
			return CodeVerdict.REFUSED;
		}
		CodeVerdict verdict = check(user, waiting.get(), given, now);
		if (verdict == CodeVerdict.ACCEPTED) {
			waiting.get().link(now);
			record(user, AuditAction.CODE_LINKED, now);
		}
		return verdict;
	}

	/**
	 * The verdict on a code given for {@code user}, whose {@code code} it is, which {@link #verify} and {@link #confirm}
	 * share: closed code entry first, then the right code that is not yet used, the right code that is ({@code USED}), and
	 * the wrong one. What it learns, a step used or a wrong code, it notes on {@code code}.
	 */
	private CodeVerdict check(UserId user, UserCode code, String given, Instant now) {
		if (code.lockedAt(now)) {
			return CodeVerdict.LOCKED;
		}
		List<Long> shown = stepsShowing(code, given, now);
		// A code that two steps show, which happens one time in a million, uses up the latest of them
		Optional<Long> unused = shown.reversed().stream().filter(code::allows).findFirst();
		if (unused.isPresent()) {
			code.accepted(unused.get());
			return CodeVerdict.ACCEPTED;
		}
		if (!shown.isEmpty()) {
			// A right code that was used: nobody was guessing, so it does not count against the person
			return CodeVerdict.USED;
		}
		if (code.refused(now)) {
			// only the wrong code that closes code entry is an entry: the answers while it is closed return above
			record(user, AuditAction.CODE_LOCKED, now);
			return CodeVerdict.LOCKED;
		}
		return CodeVerdict.REFUSED;
	}

	/** Publishes an account event of the person, in the transaction of the check, and as its last step. */
	private void record(UserId user, AuditAction action, Instant now) {
		users.findById(user.value()).ifPresent(person -> events.publishEvent(new AccountEvent(user.value(), action,
				new Target("user", user.value().toString(), person.displayName()), now)));
	}

	/**
	 * The steps, among those that count now, whose code is {@code given}: none for a wrong code. Every step is compared
	 * in constant time and none is skipped once another matched, so the time taken tells nothing about the code.
	 */
	private List<Long> stepsShowing(UserCode code, String given, Instant now) {
		Optional<String> typed = Totp.typedCode(given);
		if (typed.isEmpty()) {
			return List.of();
		}
		byte[] secret = secretOf(code);
		long current = Totp.stepAt(now);
		List<Long> steps = new ArrayList<>();
		for (long step = current - TOLERANCE_STEPS; step <= current + TOLERANCE_STEPS; step++) {
			if (sameDigits(Totp.code(secret, step), typed.get())) {
				steps.add(step);
			}
		}
		return steps;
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
		codes.save(UserCode.linked(user, cipher.encrypt(Base32.encode(newSecret())), clock.instant()));
	}

	/**
	 * Starts linking a person's phone: makes a secret that nobody has seen but the person, who takes it into an app, and
	 * keeps it sealed in a setup that waits for its first code, see {@link #confirm}. A setup that was started and not
	 * confirmed is replaced, with a secret of its own and nothing remembered of the old one.
	 * <p>
	 * Two first setups at the same moment find no row, and one of them wins the insert. The other is refused, and the
	 * secret that is stored stays the one the winner was answered with, which is the one its person is taking into an app.
	 *
	 * @return the secret in Base32, which the caller shows to the person once
	 * @throws SetupRefused when the person has a linked code already: a phone that is linked is not replaced by starting
	 * again; or when the setup lost the race described above
	 */
	@Transactional
	String startSetup(UserId user) {
		// Locked as a code is when it is checked, so that a setup started at the moment another is confirmed does not
		// replace the secret that was just linked
		Optional<UserCode> found = codes.findForUpdateByUserId(user.value());
		if (found.filter(UserCode::linked).isPresent()) {
			throw new SetupRefused(Reason.CODE_LINKED, "A phone is linked already.");
		}
		String key = Base32.encode(newSecret());
		if (found.isPresent()) {
			found.get().restart(cipher.encrypt(key));
		}
		else if (codes.insertWaiting(user.value(), cipher.encrypt(key)) == 0) {
			throw new SetupRefused(Reason.CODE_SETUP_RACE,
					"Another setup was started at the same moment, and the key it was given stands.");
		}
		return key;
	}

	private byte[] newSecret() {
		byte[] secret = new byte[SECRET_BYTES];
		random.nextBytes(secret);
		return secret;
	}

	/** Whether the person has a linked code. A setup that waits for its first code is not one. */
	boolean linked(UserId user) {
		return codes.existsByUserIdAndLinkedAtIsNotNull(user.value());
	}

	/**
	 * Everyone who has a linked code, for a list that tells who is ready. A setup that waits for its first code is not
	 * one.
	 */
	Set<UserId> linkedUsers() {
		return codes.findLinkedUserIds().stream().map(UserId::new).collect(Collectors.toSet());
	}

	/** Removes the code of a person, linked or not. Nothing happens for a person who has none. */
	@Transactional
	void reset(UserId user) {
		codes.deleteById(user.value());
	}

	/**
	 * The code the demo shows a person beside the field, which the server accepts while code entry is open, and never
	 * one that was used: the code of the current step, or the code of the next step when the current one was used,
	 * which the tolerance lets in early. When both were used there is none until the step turns. Then the answer is
	 * empty, as it is without the demo data and for a person without a linked code; {@link #linked} tells these apart.
	 */
	Optional<String> demoCode(UserId user) {
		if (!demo) {
			return Optional.empty();
		}
		return codes.findById(user.value()).filter(UserCode::linked).flatMap(this::acceptableCode);
	}

	private Optional<String> acceptableCode(UserCode code) {
		long current = Totp.stepAt(clock.instant());
		long step = code.firstAllowedFrom(current);
		if (step > current + TOLERANCE_STEPS) {
			return Optional.empty();
		}
		return Optional.of(Totp.code(secretOf(code), step));
	}
}

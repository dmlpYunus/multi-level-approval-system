package io.github.dmlpyunus.approvalsystem.identity;

import static io.github.dmlpyunus.approvalsystem.approval.CodeVerdict.ACCEPTED;
import static io.github.dmlpyunus.approvalsystem.approval.CodeVerdict.LOCKED;
import static io.github.dmlpyunus.approvalsystem.approval.CodeVerdict.REFUSED;
import static io.github.dmlpyunus.approvalsystem.approval.CodeVerdict.USED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;
import static org.awaitility.Awaitility.await;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.CodeVerdict;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.SetupRefused.Reason;
import io.github.dmlpyunus.approvalsystem.secrets.SecretCipher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;

/**
 * One-time codes against a real PostgreSQL, with a clock the tests move. Every test has a person of its own: the
 * database is shared, and what a code remembers, the last step used and the wrong attempts, belongs to its person.
 * The people are requesters, so none of them becomes an eligible approver in the shared database.
 */
@ApplicationModuleTest(extraIncludes = { "policy", "secrets" })
@Import({ TestcontainersConfiguration.class, OneTimeCodesTests.Fixtures.class })
class OneTimeCodesTests {

	/** Ten seconds into a step, so that the steps on both sides of it are whole. */
	static final Instant START = Instant.parse("2026-01-01T10:00:10Z");

	@Autowired OneTimeCodes codes;
	@Autowired UserCodeRepository userCodes;
	@Autowired AppUserRepository users;
	@Autowired DemoUserSeeder seeder;
	@Autowired SecretCipher cipher;
	@Autowired JdbcTemplate jdbc;
	@Autowired TransactionTemplate tx;
	@Autowired MutableClock clock;

	@BeforeEach
	void setUp() {
		clock.set(START);
	}

	@Test
	void aCodeIsAcceptedOnce() {
		UserId person = linkedPerson();
		String code = codeOf(person, step());

		assertThat(codes.verify(person, code)).isEqualTo(ACCEPTED);
		// the same code again is told as used, and not as wrong: the person waits for the next one
		assertThat(codes.verify(person, code)).isEqualTo(USED);
	}

	@Test
	void onlyALaterStepIsAcceptedAfterOne() {
		UserId person = linkedPerson();
		long step = step();

		assertThat(codes.verify(person, codeOf(person, step))).isEqualTo(ACCEPTED);
		// a second decision in the same 30 seconds needs the next code, which the tolerance lets in early
		assertThat(codes.verify(person, codeOf(person, step - 1))).isEqualTo(USED);
		assertThat(codes.verify(person, codeOf(person, step + 1))).isEqualTo(ACCEPTED);
		assertThat(codes.verify(person, codeOf(person, step))).isEqualTo(USED);
		assertThat(codes.verify(person, codeOf(person, step + 1))).isEqualTo(USED);
		// the codes that were refused were right, only used: not wrong ones
		assertThat(failuresOf(person)).isZero();
	}

	@Test
	void aUsedCodeIsNotAWrongCode() {
		UserId person = linkedPerson();
		String code = codeOf(person, step());
		assertThat(codes.verify(person, code)).isEqualTo(ACCEPTED);

		// tried again and again, it is refused every time and code entry stays open
		for (int retry = 1; retry <= 6; retry++) {
			assertThat(codes.verify(person, code)).as("retry %d", retry).isEqualTo(USED);
		}
		assertThat(failuresOf(person)).isZero();

		// a right code that is not used yet is accepted at once
		assertThat(codes.verify(person, codeOf(person, step() + 1))).isEqualTo(ACCEPTED);
	}

	@Test
	void aUsedCodeTriedAgainLeavesTheWrongCodesCounted() {
		UserId person = linkedPerson();
		String used = codeOf(person, step());
		String wrong = wrongCodeFor(person);
		assertThat(codes.verify(person, used)).isEqualTo(ACCEPTED);
		for (int attempt = 1; attempt <= 4; attempt++) {
			assertThat(codes.verify(person, wrong)).as("wrong code %d", attempt).isEqualTo(REFUSED);
		}
		assertThat(failuresOf(person)).isEqualTo(4);

		// the used code is refused, and it neither counts as a wrong one nor forgives the four before it: someone who
		// has seen a code used could otherwise begin the count again whenever they wished, and guess without end
		assertThat(codes.verify(person, used)).isEqualTo(USED);
		assertThat(failuresOf(person)).isEqualTo(4);

		// so the next wrong code is the fifth in a row
		assertThat(codes.verify(person, wrong)).isEqualTo(LOCKED);
	}

	/**
	 * One time in a million two steps of the tolerance show the same code. The seed of RFC 6238 does at 910737 and
	 * 910738, found by trying steps from 0: both show 911617. Used once, that code is used up for both steps.
	 */
	@Test
	void aCodeThatTwoStepsShowIsUsedUpForBoth() {
		long step = 910_737;
		assertThat(Totp.code(TotpTest.SEED, step)).isEqualTo("911617").isEqualTo(Totp.code(TotpTest.SEED, step + 1));
		UserId person = newPerson();
		jdbc.update("INSERT INTO user_code (user_id, secret, linked_at) VALUES (?, ?, now())", person.value(),
				cipher.encrypt(Base32.encode(TotpTest.SEED)));
		clock.set(Totp.endOf(step - 1).plusSeconds(10));

		assertThat(codes.verify(person, "911617")).isEqualTo(ACCEPTED);
		assertThat(codes.verify(person, "911617")).isEqualTo(USED);
		assertThat(failuresOf(person)).isZero();
	}

	@ParameterizedTest
	@CsvSource({ "-1, ACCEPTED", "1, ACCEPTED", "-2, REFUSED", "2, REFUSED" })
	void aCodeFromTheNeighbouringStepIsAccepted(long stepsAway, CodeVerdict expected) {
		UserId person = linkedPerson();
		String code = codeOf(person, step() + stepsAway);
		if (expected == REFUSED) {
			// one time in a million, a step outside the tolerance shows the code of one inside it
			assumeThat(code).isNotIn(codeOf(person, step() - 1), codeOf(person, step()), codeOf(person, step() + 1));
		}

		assertThat(codes.verify(person, code)).isEqualTo(expected);
	}

	@Test
	void fiveWrongCodesCloseCodeEntryForFiveMinutes() {
		UserId person = linkedPerson();
		String wrong = wrongCodeFor(person);

		for (int attempt = 1; attempt <= 4; attempt++) {
			assertThat(codes.verify(person, wrong)).as("wrong code %d", attempt).isEqualTo(REFUSED);
		}
		assertThat(codes.verify(person, wrong)).isEqualTo(LOCKED);

		// the right code opens nothing for five minutes, and is not used up by the try
		clock.advance(Duration.ofMinutes(5).minusSeconds(1));
		assertThat(codes.verify(person, codeOf(person, step()))).isEqualTo(LOCKED);
		clock.advance(Duration.ofSeconds(1));
		assertThat(codes.verify(person, codeOf(person, step()))).isEqualTo(ACCEPTED);
	}

	@Test
	void aWrongCodeWhileClosedDoesNotCloseItForLonger() {
		UserId person = linkedPerson();
		for (int attempt = 1; attempt <= 5; attempt++) {
			codes.verify(person, wrongCodeFor(person));
		}

		clock.advance(Duration.ofMinutes(4));
		assertThat(codes.verify(person, wrongCodeFor(person))).isEqualTo(LOCKED);

		clock.advance(Duration.ofMinutes(1));
		assertThat(codes.verify(person, codeOf(person, step()))).isEqualTo(ACCEPTED);
	}

	@Test
	void afterFiveMinutesFiveMoreWrongCodesAreNeededToCloseItAgain() {
		UserId person = linkedPerson();
		for (int attempt = 1; attempt <= 5; attempt++) {
			codes.verify(person, wrongCodeFor(person));
		}
		clock.advance(Duration.ofMinutes(5));

		for (int attempt = 1; attempt <= 4; attempt++) {
			assertThat(codes.verify(person, wrongCodeFor(person))).as("wrong code %d", attempt).isEqualTo(REFUSED);
		}
		assertThat(codes.verify(person, wrongCodeFor(person))).isEqualTo(LOCKED);
	}

	@Test
	void aRightCodeResetsTheCount() {
		UserId person = linkedPerson();
		String wrong = wrongCodeFor(person);
		for (int attempt = 1; attempt <= 4; attempt++) {
			assertThat(codes.verify(person, wrong)).isEqualTo(REFUSED);
		}

		assertThat(codes.verify(person, codeOf(person, step()))).isEqualTo(ACCEPTED);

		// the count starts again: four more are still refused, the fifth closes code entry
		for (int attempt = 1; attempt <= 4; attempt++) {
			assertThat(codes.verify(person, wrong)).as("wrong code %d", attempt).isEqualTo(REFUSED);
		}
		assertThat(codes.verify(person, wrong)).isEqualTo(LOCKED);
	}

	@Test
	void noCodeIsRefused() {
		UserId withoutCode = newPerson();
		UserId waiting = newPerson();
		// a setup that waits for its first code: a secret, not linked yet
		jdbc.update("INSERT INTO user_code (user_id, secret) VALUES (?, ?)", waiting.value(),
				cipher.encrypt(Base32.encode(new byte[20])));

		for (int attempt = 1; attempt <= 6; attempt++) {
			assertThat(codes.verify(withoutCode, "123456")).isEqualTo(REFUSED);
			assertThat(codes.verify(UserId.random(), "123456")).isEqualTo(REFUSED);
			assertThat(codes.verify(waiting, codeOf(waiting, step()))).isEqualTo(REFUSED);
		}
		assertThat(codes.linked(withoutCode)).isFalse();
		assertThat(codes.linked(waiting)).isFalse();
	}

	@Test
	void whitespaceInACodeIsIgnored() {
		Map<String, UnaryOperator<String>> typed = new LinkedHashMap<>();
		typed.put("grouped as the screen shows it", OneTimeCodesTests::grouped);
		typed.put("a space after", code -> code + " ");
		typed.put("a space before", code -> " " + code);
		typed.put("a new line after", code -> code + "\n");
		typed.put("tabs and several spaces", code -> "\t" + code.substring(0, 2) + "   " + code.substring(2, 4) + "\t"
				+ code.substring(4) + "  ");
		typed.put("a space between every digit", code -> String.join(" ", code.split("")));
		typed.put("a no-break space between the groups", code -> code.substring(0, 3) + "\u00A0" + code.substring(3));
		typed.put("a narrow no-break space between the groups",
				code -> code.substring(0, 3) + "\u202F" + code.substring(3));

		typed.forEach((how, type) -> {
			UserId person = linkedPerson();
			assertThat(codes.verify(person, type.apply(codeOf(person, step())))).as(how).isEqualTo(ACCEPTED);
		});
	}

	@Test
	void aCodeTypedWithSpacesIsCheckedLikeAnyOther() {
		UserId person = linkedPerson();
		String right = codeOf(person, step());

		// a wrong code is a wrong code however it is grouped, and counts as one
		assertThat(codes.verify(person, grouped(wrongCodeFor(person)))).isEqualTo(REFUSED);
		assertThat(failuresOf(person)).isEqualTo(1);

		assertThat(codes.verify(person, grouped(right))).isEqualTo(ACCEPTED);
		// and the code that was used is the used code however it is typed: refused, and not counted as a wrong one
		assertThat(codes.verify(person, right)).isEqualTo(USED);
		assertThat(codes.verify(person, " " + right + " ")).isEqualTo(USED);
		assertThat(codes.verify(person, grouped(right))).isEqualTo(USED);
		assertThat(failuresOf(person)).isZero();
	}

	@Test
	void anythingButSixAsciiDigitsBesideWhitespaceIsRefused() {
		Map<String, UnaryOperator<String>> mangled = new LinkedHashMap<>();
		mangled.put("a digit too many", code -> code + "0");
		mangled.put("a digit too few", code -> code.substring(1));
		mangled.put("grouped, a digit too few", code -> code.substring(1, 3) + " " + code.substring(3));
		mangled.put("grouped, a digit too many", code -> grouped(code) + " 0");
		mangled.put("groups joined by a dash", code -> code.substring(0, 3) + "-" + code.substring(3));
		mangled.put("a letter in it", code -> code.substring(0, 5) + "x");
		mangled.put("nothing", code -> "");
		mangled.put("only whitespace", code -> " \t\n ");
		mangled.put("the same digits in another script", code -> code.chars()
			.mapToObj(digit -> String.valueOf((char) ('٠' + digit - '0')))
			.reduce("", String::concat));

		mangled.forEach((how, mangle) -> {
			UserId person = linkedPerson();
			assertThat(codes.verify(person, mangle.apply(codeOf(person, step())))).as(how).isEqualTo(REFUSED);
		});
		UserId person = linkedPerson();
		assertThat(codes.verify(person, null)).as("no code at all").isEqualTo(REFUSED);
	}

	@Test
	void aMalformedCodeCountsAsAWrongOne() {
		UserId person = linkedPerson();

		for (int attempt = 1; attempt <= 4; attempt++) {
			assertThat(codes.verify(person, "abc")).as("malformed code %d", attempt).isEqualTo(REFUSED);
		}
		assertThat(codes.verify(person, null)).isEqualTo(LOCKED);
	}

	@Test
	void whatVerifyingRecordsStaysWhenTheCallersTransactionRollsBack() {
		UserId person = linkedPerson();
		String wrong = wrongCodeFor(person);
		String code = codeOf(person, step());

		tx.executeWithoutResult(status -> {
			assertThat(codes.verify(person, wrong)).isEqualTo(REFUSED);
			status.setRollbackOnly();
		});
		assertThat(failuresOf(person)).isEqualTo(1);

		tx.executeWithoutResult(status -> {
			assertThat(codes.verify(person, code)).isEqualTo(ACCEPTED);
			status.setRollbackOnly();
		});
		assertThat(codes.verify(person, code)).isEqualTo(USED);
	}

	@Test
	void aCodeIsAcceptedOnceEvenWhenTriedAtTheSameMoment() throws Exception {
		UserId person = linkedPerson();
		String code = codeOf(person, step());
		int tries = 5;
		CountDownLatch go = new CountDownLatch(1);
		List<CodeVerdict> verdicts = new ArrayList<>();

		try (ExecutorService pool = Executors.newFixedThreadPool(tries)) {
			List<Future<CodeVerdict>> answers = IntStream.range(0, tries)
				.mapToObj(attempt -> pool.submit(() -> {
					go.await();
					return codes.verify(person, code);
				}))
				.toList();
			go.countDown();
			for (Future<CodeVerdict> answer : answers) {
				try {
					verdicts.add(answer.get());
				}
				catch (ExecutionException e) {
					throw new AssertionError("A verification failed", e.getCause());
				}
			}
		}

		assertThat(verdicts).containsOnlyOnce(ACCEPTED);
		assertThat(verdicts).filteredOn(verdict -> verdict != ACCEPTED).containsOnly(USED);
		// the others found the code used: they were not guessing
		assertThat(failuresOf(person)).isZero();
	}

	/**
	 * Two first setups for the same person at the same moment: the first inserts its row and commits only once the second
	 * is waiting behind it, so the two overlap every time. The second is refused, and not with a failure of the
	 * database, and the secret that is stored stays the one the first was answered with.
	 */
	@Test
	void twoFirstSetupsAtTheSameMomentLeaveTheSecretOfTheFirst() throws Exception {
		UserId person = newPerson();
		AtomicReference<String> first = new AtomicReference<>();
		List<Future<String>> second = new ArrayList<>();

		try (ExecutorService other = Executors.newSingleThreadExecutor()) {
			tx.executeWithoutResult(status -> {
				first.set(codes.startSetup(person));
				second.add(other.submit(() -> codes.startSetup(person)));
				int me = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
				await().atMost(Duration.ofSeconds(15)).until(() -> jdbc.queryForObject(
						"SELECT count(*) FROM pg_locks WHERE NOT granted AND ? = ANY(pg_blocking_pids(pid))",
						Integer.class, me) >= 1);
			});

			assertThatThrownBy(() -> second.getFirst().get(30, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
				.cause()
				.isInstanceOf(SetupRefused.class)
				.extracting(refusal -> ((SetupRefused) refusal).reason())
				.isEqualTo(Reason.CODE_SETUP_RACE);
		}

		assertThat(keyOf(person)).isEqualTo(first.get());
		assertThat(codes.linked(person)).isFalse();
		// the person goes on from the key they were given, or starts again with a new one
		assertThat(jdbc.queryForObject("SELECT count(*) FROM user_code WHERE user_id = ?", Integer.class, person.value()))
			.isOne();
		assertThat(codes.startSetup(person)).isNotEqualTo(first.get());
	}

	@Test
	void theSecretIsSealed() {
		UserId person = linkedPerson();

		String stored = jdbc.queryForObject("SELECT secret FROM user_code WHERE user_id = ?", String.class,
				person.value());
		String key = cipher.decrypt(stored);

		assertThat(stored).startsWith("v1:").doesNotContain(key);
		// what a phone app is given: 20 random bytes in Base32
		assertThat(key).matches("[A-Z2-7]{32}");
		assertThat(Base32.decode(key)).hasSize(20);
	}

	@Test
	void everyPersonGetsASecretOfTheirOwn() {
		UserId first = linkedPerson();
		UserId second = linkedPerson();

		assertThat(keyOf(first)).isNotEqualTo(keyOf(second));
	}

	@Test
	void linkingMarksTheMomentAndResettingTakesTheCodeAway() {
		UserId person = newPerson();
		assertThat(codes.linked(person)).isFalse();

		codes.linkNow(person);

		assertThat(codes.linked(person)).isTrue();
		assertThat(jdbc.queryForObject("SELECT linked_at FROM user_code WHERE user_id = ?", OffsetDateTime.class,
				person.value()).toInstant()).isEqualTo(START);

		codes.reset(person);

		assertThat(codes.linked(person)).isFalse();
		assertThat(codes.verify(person, "123456")).isEqualTo(REFUSED);
		assertThat(codes.demoCode(person)).isEmpty();
		// resetting what is not there changes nothing
		codes.reset(person);
		codes.reset(newPerson());
	}

	@Test
	void linkingAgainGivesANewCodeThatRemembersNothing() {
		UserId person = linkedPerson();
		String before = keyOf(person);
		assertThat(codes.verify(person, codeOf(person, step()))).isEqualTo(ACCEPTED);

		codes.linkNow(person);

		assertThat(keyOf(person)).isNotEqualTo(before);
		assertThat(codes.verify(person, codeOf(person, step()))).isEqualTo(ACCEPTED);
	}

	@Test
	void eachLockIsTwiceTheOneBeforeAndAResetStartsThemAgain() {
		UserId person = linkedPerson();
		for (int attempt = 1; attempt <= 5; attempt++) {
			codes.verify(person, wrongCodeFor(person));
		}
		clock.advance(Duration.ofMinutes(5));
		for (int attempt = 1; attempt <= 5; attempt++) {
			codes.verify(person, wrongCodeFor(person));
		}
		clock.advance(Duration.ofMinutes(9).plusSeconds(59));
		assertThat(codes.verify(person, codeOf(person, step()))).isEqualTo(LOCKED);
		clock.advance(Duration.ofSeconds(1));
		assertThat(codes.verify(person, codeOf(person, step()))).isEqualTo(ACCEPTED);

		// accepted: the next lock is five minutes again
		clock.advance(Totp.STEP);
		for (int attempt = 1; attempt <= 5; attempt++) {
			codes.verify(person, wrongCodeFor(person));
		}
		clock.advance(Duration.ofMinutes(5));
		assertThat(codes.verify(person, codeOf(person, step()))).isEqualTo(ACCEPTED);

		// a code that is reset and linked again starts at five minutes too
		for (int attempt = 1; attempt <= 5; attempt++) {
			codes.verify(person, wrongCodeFor(person));
		}
		clock.advance(Duration.ofMinutes(5));
		for (int attempt = 1; attempt <= 5; attempt++) {
			codes.verify(person, wrongCodeFor(person));
		}
		codes.reset(person);
		codes.linkNow(person);
		for (int attempt = 1; attempt <= 5; attempt++) {
			codes.verify(person, wrongCodeFor(person));
		}
		clock.advance(Duration.ofMinutes(5));
		assertThat(codes.verify(person, codeOf(person, step()))).isEqualTo(ACCEPTED);
	}

	@Test
	void theDemoCodeIsTheCurrentCodeOfThePerson() {
		UserId person = linkedPerson();

		assertThat(codes.demoCode(person)).contains(codeOf(person, step()));

		clock.advance(Totp.STEP);

		assertThat(codes.demoCode(person)).contains(codeOf(person, step()));
		assertThat(codes.demoCode(newPerson())).isEmpty();
		assertThat(codes.demoCode(UserId.random())).isEmpty();
	}

	@Test
	void theDemoCodeMovesOnWhenOneIsUsed() {
		UserId person = linkedPerson();
		long step = step();
		String shown = codes.demoCode(person).orElseThrow();
		assertThat(shown).isEqualTo(codeOf(person, step));
		assertThat(codes.verify(person, shown)).isEqualTo(ACCEPTED);

		// the code that was used is not shown again: the next step's is, which the server accepts in advance
		String next = codes.demoCode(person).orElseThrow();
		assertThat(next).isEqualTo(codeOf(person, step + 1));
		assertThat(codes.verify(person, next)).isEqualTo(ACCEPTED);
	}

	@Test
	void theDemoCodeIsTheCurrentOneOnceTheUsedOnesAreBehind() {
		UserId person = linkedPerson();
		long step = step();
		assertThat(codes.verify(person, codes.demoCode(person).orElseThrow())).isEqualTo(ACCEPTED);

		clock.advance(Totp.STEP);
		assertThat(codes.demoCode(person)).contains(codeOf(person, step + 1));

		clock.advance(Totp.STEP.multipliedBy(2));
		assertThat(codes.demoCode(person)).contains(codeOf(person, step + 3));
	}

	@Test
	void aThirdDecisionInOneStepWaitsForTheNextStep() {
		UserId person = linkedPerson();
		long step = step();
		assertThat(codes.verify(person, codes.demoCode(person).orElseThrow())).isEqualTo(ACCEPTED);
		assertThat(codes.verify(person, codes.demoCode(person).orElseThrow())).isEqualTo(ACCEPTED);

		// the codes of this step and of the next are used: the server has none to accept before the step turns
		assertThat(codes.demoCode(person)).isEmpty();
		assertThat(codes.linked(person)).isTrue();

		// once the step turns, the code the phone shows is the one used already: the demo shows the next, which the
		// server accepts in advance
		clock.advance(Totp.STEP);
		assertThat(codes.demoCode(person)).contains(codeOf(person, step + 2));
		assertThat(codes.verify(person, codes.demoCode(person).orElseThrow())).isEqualTo(ACCEPTED);
	}

	@Test
	void theDemoCodeIsNotGivenWithoutTheDemoData() {
		UserId person = linkedPerson();

		assertThat(new OneTimeCodes(userCodes, users, null, cipher, clock, true).demoCode(person))
			.contains(codeOf(person, step()));
		assertThat(new OneTimeCodes(userCodes, users, null, cipher, clock, false).demoCode(person)).isEmpty();
	}

	@Test
	void everyDemoApproverAndAdminHasACodeAndSeedingAgainKeepsIt() {
		List<UUID> staff = List.of(DemoUsers.APPROVER_LEVEL_5, DemoUsers.APPROVER_LEVEL_4, DemoUsers.APPROVER_LEVEL_3,
				DemoUsers.APPROVER_LEVEL_2, DemoUsers.ADMIN);
		for (UUID id : staff) {
			assertThat(codes.linked(new UserId(id))).as(id.toString()).isTrue();
		}
		for (UUID id : List.of(DemoUsers.TRADER, DemoUsers.TRADER_2, DemoUsers.REQUESTER, DemoUsers.REQUESTER_2)) {
			assertThat(codes.linked(new UserId(id))).as(id.toString()).isFalse();
		}
		List<String> secrets = staff.stream().map(id -> keyOf(new UserId(id))).toList();

		// every start of the application seeds again
		seeder.seed();

		assertThat(staff.stream().map(id -> keyOf(new UserId(id))).toList()).isEqualTo(secrets);
	}

	/** A requester: not an approver, so this person never becomes eligible for anyone's request. */
	private UserId newPerson() {
		AppUser person = AppUser.requester("person-" + UUID.randomUUID(), "Person", "person@example.com",
				"+905550000003");
		return users.save(person).id();
	}

	private UserId linkedPerson() {
		UserId person = newPerson();
		codes.linkNow(person);
		return person;
	}

	private long step() {
		return Totp.stepAt(clock.instant());
	}

	/** How many wrong codes in a row the person has. */
	private int failuresOf(UserId person) {
		return jdbc.queryForObject("SELECT failures FROM user_code WHERE user_id = ?", Integer.class, person.value());
	}

	/** The Base32 key the person's phone was given, opened from the database. */
	private String keyOf(UserId person) {
		String sealed = jdbc.queryForObject("SELECT secret FROM user_code WHERE user_id = ?", String.class,
				person.value());
		return cipher.decrypt(sealed);
	}

	/** The code the person's phone shows during {@code step}, worked out from the stored secret as the phone does. */
	private String codeOf(UserId person, long step) {
		return Totp.code(Base32.decode(keyOf(person)), step);
	}

	/** A code as the screen shows it: three digits, a space, three digits. */
	private static String grouped(String code) {
		return code.substring(0, 3) + " " + code.substring(3);
	}

	/** A code that is wrong now: not the code of this step, nor of the steps on both sides, which also count. */
	private String wrongCodeFor(UserId person) {
		Set<String> right = Set.copyOf(List.of(codeOf(person, step() - 1), codeOf(person, step()),
				codeOf(person, step() + 1)));
		return IntStream.iterate(0, n -> n + 1)
			.mapToObj(n -> String.format(Locale.ROOT, "%06d", n))
			.filter(code -> !right.contains(code))
			.findFirst()
			.orElseThrow();
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class Fixtures {

		@Bean
		@Primary
		MutableClock mutableClock() {
			return new MutableClock();
		}
	}

	static class MutableClock extends Clock {

		private Instant now = START;

		void set(Instant instant) {
			now = instant;
		}

		void advance(Duration duration) {
			now = now.plus(duration);
		}

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}
	}
}

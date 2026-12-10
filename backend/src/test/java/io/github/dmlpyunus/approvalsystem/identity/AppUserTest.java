package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.function.Consumer;

class AppUserTest {

	static final Instant CHANGED_AT = Instant.parse("2026-01-01T10:00:00.700Z");

	/** The text of {@link #CHANGED_AT} as a token carries it. */
	static final String CHANGED_AT_STAMP = "2026-01-01T10:00:00.700Z";

	@Test
	void approversNeedAnApprovalLevelOfAtLeastOne() {
		assertThatIllegalArgumentException()
			.isThrownBy(() -> AppUser.approver("ayse", "Ayşe Kaya", "ayse@example.com", "+905550000000", 0));
	}

	@Test
	void aRequesterHasNoApprovalLevel() {
		AppUser requester = AppUser.requester("ayse", "Ayşe Şahin", "ayse@example.com", "+905550000000");

		assertThat(requester.role()).isEqualTo(Role.REQUESTER);
		assertThat(requester.approvalLevel()).isNull();
	}

	@Test
	void aUserIsMadeWithTheRoleAndTheLevelThatFitIt() {
		for (Role role : List.of(Role.TRADER, Role.REQUESTER, Role.ADMIN)) {
			AppUser user = AppUser.of(role, "ada", "Ada Admin", "ada@example.com", "+905550000100", null);

			assertThat(user.role()).isEqualTo(role);
			assertThat(user.approvalLevel()).isNull();
			assertThat(user.active()).isTrue();
		}
		AppUser approver = AppUser.of(Role.APPROVER, "ada", "Ada Admin", "ada@example.com", "+905550000100", 3);
		assertThat(approver.role()).isEqualTo(Role.APPROVER);
		assertThat(approver.approvalLevel()).isEqualTo(3);

		assertThatIllegalArgumentException()
			.isThrownBy(() -> AppUser.of(Role.APPROVER, "ada", "Ada Admin", "ada@example.com", "+905550000100", null));
		assertThatIllegalArgumentException()
			.isThrownBy(() -> AppUser.of(Role.APPROVER, "ada", "Ada Admin", "ada@example.com", "+905550000100", 0));
		for (Role role : List.of(Role.TRADER, Role.REQUESTER, Role.ADMIN)) {
			assertThatIllegalArgumentException()
				.isThrownBy(() -> AppUser.of(role, "ada", "Ada Admin", "ada@example.com", "+905550000100", 1));
		}
	}

	@Test
	void changingTheDetailsSaysWhatChangedInTheOrderOfTheFields() {
		AppUser approver = AppUser.approver("ada", "Ada Admin", "ada@example.com", "+905550000100", 2);

		List<Change> changes = approver.change("Ada Lovelace", "ada@example.com", "+905550000101", 4);

		assertThat(changes).containsExactly(new Change("displayName", "Ada Admin", "Ada Lovelace"),
				new Change("phoneNumber", "+905550000100", "+905550000101"), new Change("approvalLevel", "2", "4"));
		assertThat(approver.displayName()).isEqualTo("Ada Lovelace");
		assertThat(approver.email()).isEqualTo("ada@example.com");
		assertThat(approver.phoneNumber()).isEqualTo("+905550000101");
		assertThat(approver.approvalLevel()).isEqualTo(4);
		// the username and the role are not the user's to change
		assertThat(approver.username()).isEqualTo("ada");
		assertThat(approver.role()).isEqualTo(Role.APPROVER);
	}

	@Test
	void theDetailsAUserHasAreNoChange() {
		AppUser trader = AppUser.trader("ada", "Ada Admin", "ada@example.com", "+905550000100");

		assertThat(trader.change("Ada Admin", "ada@example.com", "+905550000100", null)).isEmpty();
	}

	@Test
	void aLevelThatDoesNotFitTheRoleIsRefusedAndChangesNothing() {
		AppUser trader = AppUser.trader("ada", "Ada Admin", "ada@example.com", "+905550000100");
		AppUser approver = AppUser.approver("bob", "Bob Approver", "bob@example.com", "+905550000102", 2);

		assertThatIllegalArgumentException()
			.isThrownBy(() -> trader.change("Ada Lovelace", "ada@example.com", "+905550000100", 3));
		assertThatIllegalArgumentException()
			.isThrownBy(() -> approver.change("Bob Approver", "bob@example.com", "+905550000102", null));
		assertThatIllegalArgumentException()
			.isThrownBy(() -> approver.change("Bob Approver", "bob@example.com", "+905550000102", 0));

		assertThat(trader.displayName()).isEqualTo("Ada Admin");
		assertThat(approver.approvalLevel()).isEqualTo(2);
	}

	@Test
	void aPersonWhoseCredentialsNeverChangedHasNoStampAndAcceptsATokenThatCarriesNone() {
		AppUser user = AppUser.trader("ada", "Ada Admin", "ada@example.com", "+905550000100");

		assertThat(user.credentialsChangedAt()).isNull();
		assertThat(user.credentialsStamp()).isNull();
		assertThat(user.acceptsStamp(null)).isTrue();
		assertThat(user.acceptsStamp(CHANGED_AT_STAMP)).isFalse();
	}

	@Test
	void everyChangeThatEndsTokensNotesAStampAndOnlyThatStampIsAccepted() {
		List<Consumer<AppUser>> changes = List.of(
				user -> user.choosePassword("{noop}a-password-of-my-own", CHANGED_AT), user -> user.close(CHANGED_AT),
				user -> user.resetPassword("{noop}the-one-time-one", CHANGED_AT, CHANGED_AT.plusSeconds(60)),
				user -> user.resetCode(CHANGED_AT));
		for (Consumer<AppUser> change : changes) {
			AppUser user = AppUser.approver("ada", "Ada Admin", "ada@example.com", "+905550000100", 2);

			change.accept(user);

			assertThat(user.credentialsChangedAt()).isEqualTo(CHANGED_AT);
			assertThat(user.credentialsStamp()).isEqualTo(CHANGED_AT_STAMP);
			assertThat(user.acceptsStamp(CHANGED_AT_STAMP)).isTrue();
			// a token from before the change carries none, or another; and a stamp is compared as the moment it says
			assertThat(user.acceptsStamp(null)).isFalse();
			assertThat(user.acceptsStamp("2026-01-01T10:00:00.699999Z")).isFalse();
			assertThat(user.acceptsStamp("2026-01-01T10:00:00.700001Z")).isFalse();
			assertThat(user.acceptsStamp("2026-01-01T10:00:00.7Z")).isTrue();
			assertThat(user.acceptsStamp("not a moment")).isFalse();
			assertThat(user.acceptsStamp("")).isFalse();
		}
	}

	@Test
	void aStampIsNeverOneThatCameBeforeWhateverTheClockSays() {
		AppUser user = AppUser.trader("ada", "Ada Admin", "ada@example.com", "+905550000100");
		user.close(CHANGED_AT);
		String first = user.credentialsStamp();

		// the clock stands still: the next change is one microsecond later, and the one after it too
		user.reopen();
		user.resetPassword("{noop}the-one-time-one", CHANGED_AT, CHANGED_AT.plusSeconds(60));
		assertThat(user.credentialsChangedAt()).isEqualTo(CHANGED_AT.plus(1, ChronoUnit.MICROS));
		user.resetCode(CHANGED_AT);
		assertThat(user.credentialsChangedAt()).isEqualTo(CHANGED_AT.plus(2, ChronoUnit.MICROS));
		// it goes back: the stamp does not
		user.resetCode(CHANGED_AT.minusSeconds(60));
		assertThat(user.credentialsChangedAt()).isEqualTo(CHANGED_AT.plus(3, ChronoUnit.MICROS));
		// it goes on: the stamp is the moment itself
		user.choosePassword("{noop}a-password-of-my-own", CHANGED_AT.plusSeconds(5));
		assertThat(user.credentialsChangedAt()).isEqualTo(CHANGED_AT.plusSeconds(5));

		// a token from before any of these changes is accepted after none of them
		assertThat(user.acceptsStamp(first)).isFalse();
	}

	@Test
	void aStampIsKeptInWholeMicrosecondsAsTheDatabaseKeepsThem() {
		AppUser user = AppUser.trader("ada", "Ada Admin", "ada@example.com", "+905550000100");

		user.close(Instant.parse("2026-01-01T10:00:00.123456789Z"));

		assertThat(user.credentialsChangedAt()).isEqualTo(Instant.parse("2026-01-01T10:00:00.123456Z"));
		assertThat(user.credentialsStamp()).isEqualTo("2026-01-01T10:00:00.123456Z");
		assertThat(user.acceptsStamp("2026-01-01T10:00:00.123456Z")).isTrue();
		assertThat(user.acceptsStamp("2026-01-01T10:00:00.123457Z")).isFalse();
		assertThat(user.acceptsStamp("2026-01-01T10:00:00.123456789Z")).isFalse();
	}

	@Test
	void openingAnAccountAgainKeepsTheStampSoTheTokensFromBeforeTheClosingStayEnded() {
		AppUser user = AppUser.trader("ada", "Ada Admin", "ada@example.com", "+905550000100");
		user.choosePassword("{noop}a-password-of-my-own", Instant.parse("2025-12-31T10:00:00Z"));
		String beforeTheClosing = user.credentialsStamp();

		user.close(CHANGED_AT);
		String closing = user.credentialsStamp();
		user.reopen();

		assertThat(user.active()).isTrue();
		assertThat(user.credentialsStamp()).isEqualTo(closing).isNotEqualTo(beforeTheClosing);
		assertThat(user.acceptsStamp(beforeTheClosing)).isFalse();
		assertThat(user.acceptsStamp(closing)).isTrue();
	}

	@Test
	void closingTheAccountEndsTheTokensAndNothingElse() {
		AppUser user = AppUser.trader("ada", "Ada Admin", "ada@example.com", "+905550000100");
		user.changePassword("{noop}a-password-of-my-own");

		user.close(CHANGED_AT);

		assertThat(user.active()).isFalse();
		assertThat(user.canLogIn()).isFalse();
		assertThat(user.passwordHash()).isEqualTo("{noop}a-password-of-my-own");
		assertThat(user.passwordChangeRequired()).isFalse();
	}

	@Test
	void resettingThePasswordAsksForAnotherAndEndsTheTokens() {
		AppUser user = AppUser.trader("ada", "Ada Admin", "ada@example.com", "+905550000100");
		user.choosePassword("{noop}a-password-of-my-own", Instant.parse("2025-12-31T10:00:00Z"));
		assertThat(user.passwordChangeRequired()).isFalse();

		user.resetPassword("{noop}the-one-time-one", CHANGED_AT, CHANGED_AT.plusSeconds(60));

		assertThat(user.passwordHash()).isEqualTo("{noop}the-one-time-one");
		assertThat(user.passwordChangeRequired()).isTrue();
		assertThat(user.credentialsChangedAt()).isEqualTo(CHANGED_AT);
		assertThat(user.active()).isTrue();
	}

	@Test
	void aOneTimePasswordExpiresWhereItIsNotedAndAChosenOneNeverDoes() {
		AppUser user = AppUser.trader("ada", "Ada Admin", "ada@example.com", "+905550000100");
		user.resetPassword("{noop}the-one-time-one", CHANGED_AT, CHANGED_AT.plusSeconds(60));

		assertThat(user.oneTimePasswordExpiredAt(CHANGED_AT.plusSeconds(59))).isFalse();
		assertThat(user.oneTimePasswordExpiredAt(CHANGED_AT.plusSeconds(60))).isTrue();

		user.choosePassword("{noop}a-password-of-my-own", CHANGED_AT.plusSeconds(10));

		assertThat(user.oneTimePasswordExpiresAt()).isNull();
		assertThat(user.oneTimePasswordExpiredAt(CHANGED_AT.plusSeconds(3600))).isFalse();
	}

	@Test
	void aOneTimePasswordWithoutAMomentNeverExpires() {
		AppUser user = AppUser.trader("ada", "Ada Admin", "ada@example.com", "+905550000100");
		user.requirePasswordChange();

		assertThat(user.oneTimePasswordExpiredAt(CHANGED_AT.plusSeconds(1_000_000_000))).isFalse();
	}

	@Test
	void resettingTheCodeEndsTheTokensAndNothingElse() {
		AppUser user = AppUser.approver("ada", "Ada Admin", "ada@example.com", "+905550000100", 2);
		user.changePassword("{noop}a-password-of-my-own");

		user.resetCode(CHANGED_AT);

		assertThat(user.credentialsChangedAt()).isEqualTo(CHANGED_AT);
		assertThat(user.passwordHash()).isEqualTo("{noop}a-password-of-my-own");
		assertThat(user.passwordChangeRequired()).isFalse();
		assertThat(user.active()).isTrue();
	}
}

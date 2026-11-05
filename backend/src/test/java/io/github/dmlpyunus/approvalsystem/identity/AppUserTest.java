package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;

class AppUserTest {

	static final Instant CHANGED_AT = Instant.parse("2026-01-01T10:00:00.700Z");

	/** Where the tokens that count begin after a change by an admin at {@link #CHANGED_AT}. */
	static final Instant NEXT_SECOND = Instant.parse("2026-01-01T10:00:01Z");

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
	void aTokenCountsUnlessTheCredentialsChangedAfterItsSecond() {
		AppUser user = AppUser.trader("ada", "Ada Admin", "ada@example.com", "+905550000100");
		assertThat(user.credentialsChangedAt()).isNull();
		// nothing changed: every token counts, also one that says nothing of when it was issued
		assertThat(user.acceptsTokenIssuedAt(Instant.parse("2020-01-01T00:00:00Z"))).isTrue();
		assertThat(user.acceptsTokenIssuedAt(null)).isTrue();

		user.choosePassword("{noop}a-password-of-my-own", CHANGED_AT);

		// a token carries whole seconds: the one issued in the second of the change counts, as the change's own does
		assertThat(user.acceptsTokenIssuedAt(Instant.parse("2026-01-01T09:59:59Z"))).isFalse();
		assertThat(user.acceptsTokenIssuedAt(Instant.parse("2026-01-01T10:00:00Z"))).isTrue();
		assertThat(user.acceptsTokenIssuedAt(Instant.parse("2026-01-01T10:00:01Z"))).isTrue();
		assertThat(user.acceptsTokenIssuedAt(null)).isFalse();
	}

	@Test
	void closingTheAccountEndsTheTokensAndOpeningItAgainDoesNotBringThemBack() {
		AppUser user = AppUser.trader("ada", "Ada Admin", "ada@example.com", "+905550000100");

		user.close(CHANGED_AT);

		assertThat(user.active()).isFalse();
		assertThat(user.credentialsChangedAt()).isEqualTo(NEXT_SECOND);
		user.reopen();
		assertThat(user.active()).isTrue();
		assertThat(user.credentialsChangedAt()).isEqualTo(NEXT_SECOND);
		assertThat(user.acceptsTokenIssuedAt(Instant.parse("2026-01-01T09:59:59Z"))).isFalse();
		assertThat(user.acceptsTokenIssuedAt(Instant.parse("2026-01-01T10:00:00Z"))).isFalse();
	}

	@Test
	void resettingThePasswordAsksForAnotherAndEndsTheTokens() {
		AppUser user = AppUser.trader("ada", "Ada Admin", "ada@example.com", "+905550000100");
		user.choosePassword("{noop}a-password-of-my-own", Instant.parse("2025-12-31T10:00:00Z"));
		assertThat(user.passwordChangeRequired()).isFalse();

		user.resetPassword("{noop}the-one-time-one", CHANGED_AT);

		assertThat(user.passwordHash()).isEqualTo("{noop}the-one-time-one");
		assertThat(user.passwordChangeRequired()).isTrue();
		assertThat(user.credentialsChangedAt()).isEqualTo(NEXT_SECOND);
		assertThat(user.active()).isTrue();
	}

	@Test
	void resettingTheCodeEndsTheTokensAndNothingElse() {
		AppUser user = AppUser.approver("ada", "Ada Admin", "ada@example.com", "+905550000100", 2);
		user.changePassword("{noop}a-password-of-my-own");

		user.resetCode(CHANGED_AT);

		assertThat(user.credentialsChangedAt()).isEqualTo(NEXT_SECOND);
		assertThat(user.passwordHash()).isEqualTo("{noop}a-password-of-my-own");
		assertThat(user.passwordChangeRequired()).isFalse();
		assertThat(user.active()).isTrue();
	}

	@Test
	void anAdminsChangeEndsEveryTokenIssuedUpToAndWithinItsSecond() {
		// A token carries whole seconds, so one issued in the second of the change, a moment before it, cannot be told
		// from one issued after. The moment noted is the next whole second: that is where the tokens that count begin.
		List<Consumer<AppUser>> changes = List.of(user -> user.close(CHANGED_AT),
				user -> user.resetPassword("{noop}the-one-time-one", CHANGED_AT), user -> user.resetCode(CHANGED_AT));
		for (Consumer<AppUser> change : changes) {
			AppUser user = AppUser.approver("ada", "Ada Admin", "ada@example.com", "+905550000100", 2);

			change.accept(user);

			assertThat(user.credentialsChangedAt()).isEqualTo(NEXT_SECOND);
			assertThat(user.acceptsTokenIssuedAt(Instant.parse("2026-01-01T09:59:59Z"))).isFalse();
			assertThat(user.acceptsTokenIssuedAt(Instant.parse("2026-01-01T10:00:00Z"))).isFalse();
			assertThat(user.acceptsTokenIssuedAt(NEXT_SECOND)).isTrue();
		}
	}

	@Test
	void aChangeOnTheTurnOfASecondEndsTheTokensOfThatSecondToo() {
		for (String moment : List.of("2026-01-01T10:00:00Z", "2026-01-01T10:00:00.000001Z", "2026-01-01T10:00:00.999999Z")) {
			AppUser user = AppUser.trader("ada", "Ada Admin", "ada@example.com", "+905550000100");

			user.close(Instant.parse(moment));

			assertThat(user.credentialsChangedAt()).as(moment).isEqualTo(NEXT_SECOND);
			assertThat(user.acceptsTokenIssuedAt(Instant.parse("2026-01-01T10:00:00Z"))).as(moment).isFalse();
		}
	}

	@Test
	void aPersonsOwnPasswordChangeNotesTheMomentAsItIsAndKeepsTheTokenItReturns() {
		AppUser user = AppUser.trader("ada", "Ada Admin", "ada@example.com", "+905550000100");

		user.choosePassword("{noop}a-password-of-my-own", CHANGED_AT);

		// the token the change returns is issued in the second of the change, and counts
		assertThat(user.credentialsChangedAt()).isEqualTo(CHANGED_AT);
		assertThat(user.acceptsTokenIssuedAt(Instant.parse("2026-01-01T10:00:00Z"))).isTrue();
	}
}

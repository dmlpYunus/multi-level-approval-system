package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * What a login refusal costs, with no application around it: a login the service refuses for a username that is not
 * there or is closed spends the time of one hash check, as a wrong password does, so the time tells none of them apart.
 */
class AuthServiceTest {

	private final AtomicInteger matches = new AtomicInteger();
	private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder(4);
	private final PasswordEncoder counting = new PasswordEncoder() {
		@Override
		public String encode(CharSequence rawPassword) {
			return bcrypt.encode(rawPassword);
		}

		@Override
		public boolean matches(CharSequence rawPassword, String encodedPassword) {
			matches.incrementAndGet();
			return bcrypt.matches(rawPassword, encodedPassword);
		}
	};
	private final AppUserRepository users = mock(AppUserRepository.class);
	private AuthService service;

	@BeforeEach
	void setUp() {
		service = new AuthService(users, mock(OneTimeCodes.class), counting, mock(JwtEncoder.class),
				mock(ApplicationEventPublisher.class), Clock.fixed(Instant.parse("2026-01-01T10:00:00Z"), ZoneOffset.UTC),
				Duration.ofMinutes(30));
		matches.set(0); // the constructor encodes once; only the logins are counted
	}

	@Test
	void anUnknownUsernameIsCheckedAgainstAHashAllTheSame() {
		when(users.findByUsername("nobody")).thenReturn(Optional.empty());

		assertThat(service.logIn("nobody", "whatever-password")).isEmpty();
		assertThat(matches).hasValue(1);
	}

	@Test
	void aClosedAccountIsCheckedAgainstAHashAllTheSame() {
		AppUser closed = AppUser.requester("closed.person", "Closed Person", "closed@example.com", "+905550000001");
		closed.changePassword(bcrypt.encode("the-right-password"));
		closed.close(Instant.parse("2026-01-01T09:00:00Z"));
		when(users.findByUsername("closed.person")).thenReturn(Optional.of(closed));

		assertThat(service.logIn("closed.person", "the-right-password")).isEmpty();
		assertThat(matches).hasValue(1);
	}

	@Test
	void anExpiredOneTimePasswordIsRefusedOnlyWhenItIsRight() {
		AppUser person = AppUser.requester("waiting", "Waiting Person", "waiting@example.com", "+905550000002");
		person.resetPassword(bcrypt.encode("the-one-time-one"), Instant.parse("2025-12-28T10:00:00Z"),
				Instant.parse("2025-12-31T10:00:00Z"));
		when(users.findByUsername("waiting")).thenReturn(Optional.of(person));

		assertThatThrownBy(() -> service.logIn("waiting", "the-one-time-one")).isInstanceOfSatisfying(LoginRefused.class,
				refused -> assertThat(refused.reason()).isEqualTo(LoginRefused.Reason.ONE_TIME_PASSWORD_EXPIRED));
		// the refusal costs one hash check, as a wrong password does
		assertThat(matches).hasValue(1);
		// a wrong password gets the plain answer, and costs a hash check as the others do
		matches.set(0);
		assertThat(service.logIn("waiting", "another-password")).isEmpty();
		assertThat(matches).hasValue(1);
	}

	@Test
	void aPasswordTooLongForTheHashIsCheckedByNoHash() {
		String tooLong = "a".repeat(UserRules.PASSWORD_MAX_BYTES + 1);

		assertThat(service.logIn("nobody", tooLong)).isEmpty();
		assertThat(matches).hasValue(0);
	}
}

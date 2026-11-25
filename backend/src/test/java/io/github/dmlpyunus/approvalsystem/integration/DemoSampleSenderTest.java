package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalStatus;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import io.github.dmlpyunus.approvalsystem.identity.Role;
import io.github.dmlpyunus.approvalsystem.identity.UserLookup;
import io.github.dmlpyunus.approvalsystem.identity.UserSummary;
import io.github.dmlpyunus.approvalsystem.integration.SystemRequests.Submitted;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * The samples are a nicety of the demo: when one demo system fails to send its sample in a way nobody expected, the
 * other still sends its own, and the application still starts. The admin's button still hears of it.
 */
class DemoSampleSenderTest {

	static final Instant NOW = Instant.parse("2026-11-18T10:00:00Z");

	static final SystemPrincipal ANNOUNCEMENTS = new SystemPrincipal(DemoSystems.ANNOUNCEMENTS, "announcement");
	static final SystemPrincipal PRICE_CHANGES = new SystemPrincipal(DemoSystems.PRICE_CHANGES, "price-change");

	final SystemRequests requests = mock(SystemRequests.class);
	final SystemRequestRepository sent = mock(SystemRequestRepository.class);
	final ConnectedSystemRepository systems = mock(ConnectedSystemRepository.class);
	final ApprovalService approvals = mock(ApprovalService.class);
	final UserLookup users = mock(UserLookup.class);

	final DemoSampleSender sender = new DemoSampleSender(requests, sent, systems, approvals, users, true);

	/** What the online shop's sample opens. */
	final SystemRequestView priceChange = new SystemRequestView("ornek-1", UUID.randomUUID(),
			ApprovalStatus.PENDING_APPROVAL, NOW.plus(Duration.ofHours(24)));

	/**
	 * Both demo systems are open, the people their samples are for too, and neither has sent a request or has one
	 * pending. The announcement system's sample fails as the gate opens it.
	 */
	@BeforeEach
	void theAnnouncementSystemFails() {
		when(systems.findById(DemoSystems.ANNOUNCEMENTS)).thenReturn(Optional.of(system(ANNOUNCEMENTS,
				"Duyuru sistemi", "Toplu duyuru")));
		when(systems.findById(DemoSystems.PRICE_CHANGES)).thenReturn(Optional.of(system(PRICE_CHANGES,
				"Online mağaza", "Fiyat değişikliği")));
		when(users.activeByUsername("requester")).thenReturn(Optional.of(requester(DemoUsers.REQUESTER, "requester")));
		when(users.activeByUsername("requester2"))
			.thenReturn(Optional.of(requester(DemoUsers.REQUESTER_2, "requester2")));
		when(requests.submit(eq(ANNOUNCEMENTS), any()))
			.thenThrow(new IllegalStateException("The audit trail could not be appended"));
		when(requests.submit(eq(PRICE_CHANGES), any())).thenReturn(new Submitted(priceChange, true));
	}

	@Test
	void theOtherSystemStillSendsItsSample() {
		assertThat(sender.topUp()).containsExactly(priceChange);
	}

	@Test
	void theApplicationStillStarts() {
		assertThatNoException().isThrownBy(sender::atStartup);

		verify(requests).submit(eq(PRICE_CHANGES), any());
	}

	/** The announcements go first where the two have sent as many, and the admin is answered with the failure. */
	@Test
	void theButtonStillHearsOfIt() {
		assertThatIllegalStateException().isThrownBy(sender::sendNext)
			.withMessage("The audit trail could not be appended");
	}

	private static ConnectedSystem system(SystemPrincipal principal, String name, String requestType) {
		return ConnectedSystem.register(principal.id(), name, requestType, null, principal.code(), null,
				SystemKey.hash("mlas_test"), "v1:sealed", NOW);
	}

	private static UserSummary requester(UUID id, String username) {
		return new UserSummary(id, username, username, Role.REQUESTER, null, NOW);
	}
}

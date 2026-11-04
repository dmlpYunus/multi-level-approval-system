package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalStatus;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * What the controller makes of an insert that fails, with the service stubbed and no application around it. Another
 * call that took the id first is a lost race, which RequestRaceTests runs for real.
 */
class RequestControllerTest {

	static final SystemPrincipal SYSTEM = new SystemPrincipal(UUID.randomUUID(), "price-change");
	static final NewRequest REQUEST = new NewRequest("shop-17", 3, "requester", "Kulaklık indirimi %20", null);
	static final DataIntegrityViolationException FAILED = new DataIntegrityViolationException("The insert failed");

	/** A service whose submission fails with {@link #FAILED}, and which finds {@code existing} under the id. */
	private static RequestController failingToSubmit(SystemRequestView existing) {
		return new RequestController(new SystemRequests(null, null, null, null) {
			@Override
			public Submitted submit(SystemPrincipal system, NewRequest request) {
				throw FAILED;
			}

			@Override
			public Optional<SystemRequestView> existing(SystemPrincipal system, NewRequest request) {
				return Optional.ofNullable(existing);
			}
		});
	}

	@Test
	void aCallThatLostTheRaceAnswersWithTheRequestThatWon() {
		SystemRequestView won = new SystemRequestView("shop-17", UUID.randomUUID(), ApprovalStatus.PENDING_APPROVAL,
				Instant.parse("2026-11-04T10:00:00Z"));

		ResponseEntity<SystemRequestView> answer = failingToSubmit(won).open(SYSTEM, REQUEST);

		assertThat(answer.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(answer.getBody()).isEqualTo(won);
	}

	@Test
	void anInsertThatFailsWithNoRequestUnderTheIdIsNotAMissingRequest() {
		// Nothing was won: the failure is not a race, and it is told as it is. It is not "No request with id shop-17"
		assertThatThrownBy(() -> failingToSubmit(null).open(SYSTEM, REQUEST)).isSameAs(FAILED);
	}
}

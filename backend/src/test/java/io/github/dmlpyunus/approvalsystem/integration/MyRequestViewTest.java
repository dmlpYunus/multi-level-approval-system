package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalStatus;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalView;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

class MyRequestViewTest {

	static final Instant SUBMITTED = Instant.parse("2026-11-04T10:00:00Z");
	static final Instant DEADLINE = Instant.parse("2026-11-04T10:30:00Z");
	static final Map<String, String> KINDS = Map.of("price-change", "Fiyat değişikliği");

	@Test
	void aRequestIsShownAsItsRequesterMayReadIt() {
		ApprovalView waiting = view(UUID.randomUUID(), "price-change", ApprovalStatus.PENDING_APPROVAL);

		assertThat(MyRequestView.of(waiting, "Fiyat değişikliği")).isEqualTo(new MyRequestView(waiting.id(),
				"price-change", "Fiyat değişikliği", "Kulaklık indirimi %20", ApprovalStatus.PENDING_APPROVAL,
				SUBMITTED, DEADLINE));
	}

	@Test
	void theTimeToDecideIsShownOnlyWhileTheRequestWaits() {
		for (ApprovalStatus status : ApprovalStatus.values()) {
			ApprovalView request = view(UUID.randomUUID(), "price-change", status);

			MyRequestView shown = MyRequestView.of(request, "Fiyat değişikliği");

			assertThat(shown.decideBy()).as(status.name())
				.isEqualTo(status == ApprovalStatus.PENDING_APPROVAL ? DEADLINE : null);
		}
	}

	@Test
	void aKindIsWhatTheSystemOfTheTypeCallsIt() {
		List<ApprovalView> requests = List.of(view(UUID.randomUUID(), "price-change", ApprovalStatus.APPROVED),
				view(UUID.randomUUID(), "expense-claim", ApprovalStatus.APPROVED));

		assertThat(MyRequestView.listOf(requests, KINDS)).extracting(MyRequestView::type, MyRequestView::kind)
			.containsExactly(tuple("price-change", "Fiyat değişikliği"), tuple("expense-claim", null));
	}

	@Test
	void aRequestReadTwiceIsListedOnceWhereItWasFirstRead() {
		// The engine reads the pending requests, then the settled ones: a request that settles in between is in both
		UUID twice = UUID.randomUUID();
		UUID waiting = UUID.randomUUID();
		UUID settled = UUID.randomUUID();
		List<ApprovalView> read = List.of(
				view(twice, "price-change", ApprovalStatus.PENDING_APPROVAL),
				view(waiting, "price-change", ApprovalStatus.PENDING_APPROVAL),
				view(twice, "price-change", ApprovalStatus.CANCELLED),
				view(settled, "price-change", ApprovalStatus.REJECTED));

		List<MyRequestView> listed = MyRequestView.listOf(read, KINDS);

		assertThat(listed).extracting(MyRequestView::requestId).containsExactly(twice, waiting, settled);
		assertThat(listed.getFirst().status()).isEqualTo(ApprovalStatus.PENDING_APPROVAL);
	}

	/** A request as the engine reads it, with a level, counts and a requester id that its requester is never shown. */
	private static ApprovalView view(UUID id, String type, ApprovalStatus status) {
		return new ApprovalView(id, SubjectRef.of(type, "p-1"), "Kulaklık indirimi %20", List.of(), 3, status,
				UUID.randomUUID(), SUBMITTED, DEADLINE, 4, 2, 1, 0, false, false, false, false, null, null);
	}
}

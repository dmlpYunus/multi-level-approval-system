package io.github.dmlpyunus.approvalsystem.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.trading.OrderEvents.OrderPlaced;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.List;

/** Where a live message is sent from: no database transaction, so no pooled connection, is held while it is sent. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class LiveMessagesTests {

	@MockitoSpyBean LiveUpdates live;

	@Autowired ApplicationEventPublisher events;

	@Autowired TransactionTemplate transactions;

	@Test
	void liveMessagesAreSentOutsideATransaction() {
		List<Boolean> transactionOpen = new CopyOnWriteArrayList<>();
		doAnswer(call -> {
			transactionOpen.add(TransactionSynchronizationManager.isActualTransactionActive());
			return call.callRealMethod();
		}).when(live).toUser(any(), eq("order"), any());

		transactions.executeWithoutResult(
				status -> events.publishEvent(new OrderPlaced(UUID.randomUUID(), new UserId(UUID.randomUUID()))));

		await().untilAsserted(() -> assertThat(transactionOpen).isNotEmpty());
		assertThat(transactionOpen).containsOnly(false);
	}
}

package io.github.dmlpyunus.approvalsystem.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.QuorumRule.Count;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.kafka.autoconfigure.KafkaConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The engine's events leave the application through Kafka, keyed by the subject,
 * so every event about one order lands in the same partition, in order.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class KafkaExternalizationTests {

	@Autowired ApprovalService approvals;
	@Autowired ApprovalRequestRepository requests;
	@Autowired KafkaConnectionDetails kafka;

	@Test
	void requestAndDecisionArePublishedToTheApprovalEventsTopic() {
		String claimId = UUID.randomUUID().toString();
		UserId trader = new UserId(DemoUsers.TRADER);

		// Level 1: one approval from any approver at level 1 or above
		RequestId id = approvals.submit(SubjectRef.of("expense-claim", claimId), 1, trader, "Test order");
		approvals.approve(id, new UserId(DemoUsers.APPROVER_LEVEL_2));

		try (KafkaConsumer<String, String> consumer = consumer()) {
			consumer.subscribe(List.of("approval-events"));
			List<ConsumerRecord<String, String>> received = new ArrayList<>();

			await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
				consumer.poll(Duration.ofMillis(500)).forEach(received::add);
				// requested, the decision, granted
				assertThat(received).filteredOn(r -> claimId.equals(r.key())).hasSize(3);
			});

			assertThat(received).filteredOn(r -> claimId.equals(r.key()))
				.extracting(ConsumerRecord::value)
				.allSatisfy(json -> assertThat(json).contains(id.value().toString()))
				.anySatisfy(json -> assertThat(json).contains("eligibleApprovers"))
				.anySatisfy(json -> assertThat(json).contains("\"title\":\"Test order\"").contains("\"details\":[]"))
				.anySatisfy(json -> assertThat(json).contains("\"verdict\":\"APPROVE\""))
				.anySatisfy(json -> assertThat(json).doesNotContain("eligibleApprovers"));
		}
	}

	@Test
	void aReminderReachesTheTopicKeyedByItsSubject() {
		String claimId = UUID.randomUUID().toString();
		UserId approver = new UserId(DemoUsers.APPROVER_LEVEL_2);
		// Opened six minutes ago with ten, so that its first reminder is due now, by the real clock
		ApprovalRequest request = ApprovalRequest.submit(SubjectRef.of("expense-claim", claimId), 1,
				new UserId(DemoUsers.TRADER), "Reminded order", List.of(),
				new ApprovalPolicy(new Count(1), Duration.ofMinutes(10), false, true), List.of(approver),
				Instant.now().minus(Duration.ofMinutes(6)));
		requests.save(request);

		assertThat(approvals.remindDue()).contains(request.id());

		try (KafkaConsumer<String, String> consumer = consumer()) {
			consumer.subscribe(List.of("approval-events"));
			List<ConsumerRecord<String, String>> received = new ArrayList<>();

			await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
				consumer.poll(Duration.ofMillis(500)).forEach(received::add);
				assertThat(received).filteredOn(r -> claimId.equals(r.key())).hasSize(1);
			});

			assertThat(received).filteredOn(r -> claimId.equals(r.key())).singleElement()
				.extracting(ConsumerRecord::value)
				.satisfies(json -> assertThat(json)
					.contains(request.id().value().toString())
					.contains("\"reminder\":\"FIRST\"")
					.contains("\"awaiting\"")
					.contains(approver.value().toString())
					.contains("\"smsEnabled\":true")
					.contains("\"deadline\""));
		}
	}

	private KafkaConsumer<String, String> consumer() {
		return new KafkaConsumer<>(Map.of(
				ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", kafka.getBootstrapServers()),
				ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
				ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
				ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
				ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class));
	}
}

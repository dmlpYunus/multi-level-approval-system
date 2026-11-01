package io.github.dmlpyunus.approvalsystem.execution;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Which records on order-events are orders for the exchange. Anything else is skipped rather than retried. */
class ApprovedOrdersReaderTest {

	static final String APPROVED = "io.github.dmlpyunus.approvalsystem.trading.OrderEvents$OrderApproved";

	final ApprovedOrdersReader reader = new ApprovedOrdersReader(null, JsonMapper.builder().build(), null, null, null);

	@Test
	void readsAnApprovedOrder() {
		ConsumerRecord<String, String> record = record(APPROVED, """
				{"orderId":"7f246773-1eef-460f-a048-358497c8d6a3","symbol":"THYAO","side":"BUY","quantity":1000,
				 "price":60.5,"approvedAt":"2026-11-01T10:00:00Z"}""");

		assertThat(reader.orderOf(record)).isEqualTo(new ExchangeOrder(
				UUID.fromString("7f246773-1eef-460f-a048-358497c8d6a3"), "THYAO", "BUY", 1000, new BigDecimal("60.5")));
	}

	@Test
	void skipsARecordThatIsNotAnApprovedOrder() {
		assertThat(reader.orderOf(record(APPROVED, null))).as("no value").isNull();
		assertThat(reader.orderOf(record(APPROVED, "null"))).as("the JSON value null").isNull();
		assertThat(reader.orderOf(record(APPROVED, "not json"))).as("not JSON").isNull();
		assertThat(reader.orderOf(record(APPROVED, "{\"symbol\":\"THYAO\",\"side\":\"BUY\"}"))).as("no order id").isNull();
		assertThat(reader.orderOf(record("io.github.dmlpyunus.approvalsystem.trading.OrderEvents$OrderPlaced",
				"{\"orderId\":\"7f246773-1eef-460f-a048-358497c8d6a3\"}"))).as("another event").isNull();
	}

	static ConsumerRecord<String, String> record(String type, String value) {
		ConsumerRecord<String, String> record = new ConsumerRecord<>("order-events", 0, 0, "key", value);
		record.headers().add("__TypeId__", type.getBytes(StandardCharsets.UTF_8));
		return record;
	}
}

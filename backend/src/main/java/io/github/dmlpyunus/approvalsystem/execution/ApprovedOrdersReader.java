package io.github.dmlpyunus.approvalsystem.execution;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.github.dmlpyunus.approvalsystem.execution.ExecutionEvents.OrderExecuted;
import io.github.dmlpyunus.approvalsystem.execution.ExecutionEvents.OrderNotExecuted;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads approved orders from Kafka and sends each one to the exchange. The retry topics, the dead-letter topic and
 * the call to {@link #notExecuted} after the last attempt are set up in {@link ExecutionConfiguration}.
 */
@Component
@ConditionalOnBooleanProperty(name = "app.execution.enabled", matchIfMissing = true)
class ApprovedOrdersReader {

	/** Where trading publishes approved orders. The name is the contract, as it would be for any outside reader. */
	static final String TOPIC = "order-events";

	/** The header in which the publisher names the event's class. */
	private static final String TYPE_HEADER = "__TypeId__";

	private static final Logger log = LoggerFactory.getLogger(ApprovedOrdersReader.class);

	private final Exchange exchange;
	private final JsonMapper json;
	private final ApplicationEventPublisher publisher;
	private final TransactionTemplate transactions;
	private final Clock clock;

	ApprovedOrdersReader(Exchange exchange, JsonMapper json, ApplicationEventPublisher publisher,
			TransactionTemplate transactions, Clock clock) {
		this.exchange = exchange;
		this.json = json;
		this.publisher = publisher;
		this.transactions = transactions;
		this.clock = clock;
	}

	@KafkaListener(id = "execution", topics = TOPIC, concurrency = "${app.execution.consumers:3}",
			properties = { "auto.offset.reset=earliest",
			"key.deserializer=org.apache.kafka.common.serialization.StringDeserializer",
			"value.deserializer=org.apache.kafka.common.serialization.StringDeserializer" })
	void execute(ConsumerRecord<String, String> record) {
		ExchangeOrder order = orderOf(record);
		if (order != null) {
			String reference = exchange.execute(order);
			publish(new OrderExecuted(order.orderId(), reference, clock.instant()));
		}
	}

	/**
	 * An order on the dead-letter topic: the exchange refused it, or no attempt got an answer. In the second case the
	 * exchange may still have executed it and only the answer been lost, so it is asked before the order is given up.
	 */
	void notExecuted(ConsumerRecord<String, String> record) {
		ExchangeOrder order = orderOf(record);
		if (order == null) {
			return;
		}
		// the retry topics carry the last attempt's exception in these headers
		String reason = header(record, KafkaHeaders.EXCEPTION_MESSAGE).replaceFirst("^Listener failed; ", "");
		boolean refused = header(record, KafkaHeaders.EXCEPTION_CAUSE_FQCN).equals(ExchangeRejected.class.getName());
		Optional<String> execution = refused ? Optional.empty() : executionOf(order);
		if (execution.isPresent()) {
			log.info("Order {} was executed after all: its answers had been lost", order.orderId());
			publish(new OrderExecuted(order.orderId(), execution.get(), clock.instant()));
		}
		else {
			log.warn("Order {} was not executed: {}", order.orderId(), reason);
			publish(new OrderNotExecuted(order.orderId(), reason, clock.instant()));
		}
	}

	/** What the exchange did with the order, as far as it can be asked. */
	private Optional<String> executionOf(ExchangeOrder order) {
		try {
			return exchange.executionOf(order.orderId());
		}
		catch (ExchangeUnavailable e) {
			log.error("Order {} could not be confirmed with the exchange and is reported as not executed; "
					+ "reconcile it with the exchange's records", order.orderId(), e);
			return Optional.empty();
		}
	}

	/** In a transaction, so that the event publication registry delivers the event to the trading module. */
	private void publish(Object event) {
		transactions.executeWithoutResult(status -> publisher.publishEvent(event));
	}

	/**
	 * The approved order a record carries, or null for any other record, which is skipped: another event, or one that
	 * is empty, not JSON or missing what the exchange needs. Throwing instead would send it round the retry topics
	 * and, from the dead-letter topic, back to itself.
	 */
	ExchangeOrder orderOf(ConsumerRecord<String, String> record) {
		if (!header(record, TYPE_HEADER).endsWith("OrderApproved")) {
			return null;
		}
		Approved approved = null;
		try {
			// null for a record without a value, and for the JSON value null
			approved = record.value() == null ? null : json.readValue(record.value(), Approved.class);
		}
		catch (JacksonException e) {
			log.warn("Could not read {}-{}@{}", record.topic(), record.partition(), record.offset(), e);
		}
		if (approved == null || !approved.complete()) {
			log.warn("Skipped a record that is not an approved order: {}-{}@{}", record.topic(), record.partition(),
					record.offset());
			return null;
		}
		return new ExchangeOrder(approved.orderId(), approved.symbol(), approved.side(), approved.quantity(),
				approved.price());
	}

	private static String header(ConsumerRecord<?, ?> record, String name) {
		Header header = record.headers().lastHeader(name);
		return header == null ? "" : new String(header.value(), StandardCharsets.UTF_8);
	}

	/** The fields of trading's OrderApproved that the exchange needs. */
	@JsonIgnoreProperties(ignoreUnknown = true)
	record Approved(UUID orderId, String symbol, String side, int quantity, BigDecimal price) {

		boolean complete() {
			return orderId != null && symbol != null && side != null && price != null;
		}
	}
}

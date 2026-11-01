package io.github.dmlpyunus.approvalsystem.execution;

import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.retrytopic.RetryTopicConfiguration;
import org.springframework.kafka.retrytopic.RetryTopicConfigurationBuilder;

import java.time.Duration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty(name = "app.execution.enabled", matchIfMissing = true)
class ExecutionConfiguration {

	/** The longest wait between two attempts. */
	private static final Duration MAX_WAIT = Duration.ofMinutes(1);

	/**
	 * Republishes records to the retry and dead-letter topics exactly as they were read, as text: the application's
	 * own template writes events as JSON and would quote the JSON a second time. It is held here rather than being
	 * a template or factory bean, which would replace the application's own, and closed with the application.
	 */
	static final class Republisher implements DisposableBean {

		private final DefaultKafkaProducerFactory<String, String> producers;
		final KafkaTemplate<String, String> template;

		Republisher(ProducerFactory<?, ?> application) {
			this.producers = new DefaultKafkaProducerFactory<>(application.getConfigurationProperties(),
					new StringSerializer(), new StringSerializer());
			this.template = new KafkaTemplate<>(producers);
		}

		@Override
		public void destroy() {
			producers.destroy();
		}
	}

	@Bean
	Republisher executionRepublisher(ProducerFactory<?, ?> producers) {
		return new Republisher(producers);
	}

	/**
	 * An order the exchange did not answer for is tried again through retry topics, so the orders behind it are not
	 * held up: {@code attempts} in all, the first retry after {@code firstRetry} and each next one twice as late.
	 * An order the exchange refused goes to the dead-letter topic at once.
	 * <p>
	 * This also creates order-events and its retry topics, with a partition for each of the {@code consumers}: a
	 * consumer waits for the exchange's answer before it takes the next order, so one alone sets the pace.
	 */
	@Bean
	RetryTopicConfiguration executionRetries(Republisher republisher, @Value("${app.execution.attempts:4}") int attempts,
			@Value("${app.execution.first-retry:1s}") Duration firstRetry,
			@Value("${app.execution.consumers:3}") int consumers) {
		return RetryTopicConfigurationBuilder.newInstance()
			.includeTopic(ApprovedOrdersReader.TOPIC)
			.autoCreateTopicsWith(consumers, (short) -1)
			.maxAttempts(attempts)
			.exponentialBackoff(firstRetry.toMillis(), 2, MAX_WAIT.toMillis())
			.notRetryOn(ExchangeRejected.class)
			.traversingCauses()
			.retryTopicSuffix("-retry")
			.dltSuffix("-dlt")
			.dltHandlerMethod("approvedOrdersReader", "notExecuted")
			.create(republisher.template);
	}
}

package io.github.dmlpyunus.approvalsystem;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.github.dmlpyunus.approvalsystem.integration.FailedWebhooks;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.aop.interceptor.SimpleAsyncUncaughtExceptionHandler;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.List;

/**
 * What is logged when a method that runs asynchronously throws, with no application around it. What is logged is
 * collected where the two loggers that can write it would write it, so that nothing of it reaches the output of the
 * run.
 */
class AsyncConfigurationTest {

	final Logger ours = (Logger) LoggerFactory.getLogger(AsyncConfiguration.class);
	final Logger springs = (Logger) LoggerFactory.getLogger(SimpleAsyncUncaughtExceptionHandler.class);
	final ListAppender<ILoggingEvent> logged = new ListAppender<>();
	final AsyncUncaughtExceptionHandler handler = new AsyncConfiguration().getAsyncUncaughtExceptionHandler();

	@BeforeEach
	void collect() {
		logged.start();
		for (Logger logger : List.of(ours, springs)) {
			logger.addAppender(logged);
			logger.setAdditive(false);
		}
	}

	@AfterEach
	void stopCollecting() {
		for (Logger logger : List.of(ours, springs)) {
			logger.detachAppender(logged);
			logger.setAdditive(true);
		}
		logged.stop();
	}

	@Test
	void aWebhookThatWasNotDeliveredIsOneWarningLineWithoutAStackTrace() throws Exception {
		// the cause is the JDK's exception, whose text may name the address of the receiver
		Throwable failed = FailedWebhooks.failure("Webhook 5f9c1d6e could not be sent: ConnectException",
				new IOException("Connection refused: shop.example.com"));

		handler.handleUncaughtException(failed, aMethod(), "a parameter");

		assertThat(logged.list).singleElement().satisfies(line -> {
			assertThat(line.getLevel()).isEqualTo(Level.WARN);
			assertThat(line.getLoggerName()).isEqualTo(AsyncConfiguration.class.getName());
			assertThat(line.getFormattedMessage()).isEqualTo("Webhook 5f9c1d6e could not be sent: ConnectException");
			// the delivery is tried again, so nobody needs the trace, and it is the one place that names the receiver
			assertThat(line.getThrowableProxy()).isNull();
		});
	}

	@Test
	void anythingElseIsLoggedAsSpringDoesByDefault() throws Exception {
		IllegalStateException failure = new IllegalStateException("The connection pool is closed");

		handler.handleUncaughtException(failure, aMethod(), "a parameter");

		assertThat(logged.list).singleElement().satisfies(line -> {
			assertThat(line.getLevel()).isEqualTo(Level.ERROR);
			assertThat(line.getLoggerName()).isEqualTo(SimpleAsyncUncaughtExceptionHandler.class.getName());
			assertThat(line.getFormattedMessage()).startsWith("Unexpected exception occurred invoking async method")
				.contains("Runnable.run");
			// with the stack trace
			assertThat(line.getThrowableProxy().getClassName()).isEqualTo(IllegalStateException.class.getName());
			assertThat(line.getThrowableProxy().getMessage()).isEqualTo("The connection pool is closed");
		});
	}

	@Test
	void theDefaultExecutorOfSpringBootStaysInCharge() {
		// only the handler is given: an executor given here would take the place of the one on virtual threads
		assertThat(new AsyncConfiguration().getAsyncExecutor()).isNull();
	}

	private static Method aMethod() throws NoSuchMethodException {
		return Runnable.class.getMethod("run");
	}
}

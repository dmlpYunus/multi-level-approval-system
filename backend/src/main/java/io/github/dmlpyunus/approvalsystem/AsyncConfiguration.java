package io.github.dmlpyunus.approvalsystem;

import io.github.dmlpyunus.approvalsystem.integration.WebhookFailed;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.aop.interceptor.SimpleAsyncUncaughtExceptionHandler;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.annotation.EnableAsync;

import java.lang.reflect.Method;

/**
 * Modules react to each other's events asynchronously, after the publishing transaction commits.
 * <p>
 * Only what happens to the exceptions that such a method throws is set here; the executor stays the one of Spring Boot,
 * on virtual threads. A webhook that was not delivered is expected to happen: its event stays incomplete and is handed
 * over again, so it is logged as one warning line, the message and nothing of the trace, which would name the receiver.
 * Anything else is logged as Spring logs it, as an error with its trace.
 */
@Configuration(proxyBeanMethods = false)
@EnableAsync
class AsyncConfiguration implements AsyncConfigurer {

	private static final Logger log = LoggerFactory.getLogger(AsyncConfiguration.class);

	private final AsyncUncaughtExceptionHandler spring = new SimpleAsyncUncaughtExceptionHandler();

	@Override
	public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
		return this::handle;
	}

	private void handle(Throwable exception, Method method, Object... parameters) {
		if (exception instanceof WebhookFailed) {
			log.warn("{}", exception.getMessage());
		}
		else {
			spring.handleUncaughtException(exception, method, parameters);
		}
	}
}

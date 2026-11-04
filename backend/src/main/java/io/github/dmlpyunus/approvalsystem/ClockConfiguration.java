package io.github.dmlpyunus.approvalsystem;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
class ClockConfiguration {

	@Bean
	Clock clock() {
		// PostgreSQL keeps microseconds, so what an answer shows before the commit equals what later reads return
		return Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));
	}
}

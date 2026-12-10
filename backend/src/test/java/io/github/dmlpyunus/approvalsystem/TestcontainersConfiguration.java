package io.github.dmlpyunus.approvalsystem;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * One PostgreSQL and one Kafka for the whole test run, shared by every test context.
 * Tests therefore never assume an empty database; the one that needs one makes a database of its own on this
 * PostgreSQL and points its context at it itself, without importing this class, whose properties would win
 * (RealModeTests).
 * <p>
 * They are not beans: Spring Boot stops container beans with the first context that closes, and the contexts still
 * open would then wait on them at shutdown. They stop when the test JVM exits.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	public static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse("apache/kafka:4.3.2"))
		.withStartupAttempts(2);

	public static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
			DockerImageName.parse("postgres:18-alpine"));

	static {
		// Spring keeps every test context it has started, each with a pool of ten connections: more than PostgreSQL's
		// default of a hundred once a dozen contexts are open.
		POSTGRES.setCommand("postgres", "-c", "fsync=off", "-c", "max_connections=300");
		Startables.deepStart(KAFKA, POSTGRES).join();
	}

	@Bean
	DynamicPropertyRegistrar containers() {
		return properties -> {
			properties.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
			properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
			properties.add("spring.datasource.username", POSTGRES::getUsername);
			properties.add("spring.datasource.password", POSTGRES::getPassword);
		};
	}
}

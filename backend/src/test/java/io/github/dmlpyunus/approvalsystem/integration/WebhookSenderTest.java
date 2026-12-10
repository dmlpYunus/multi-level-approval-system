package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

/** The webhook call itself, against receivers that answer as each test tells them to. */
class WebhookSenderTest {

	static final String SECRET = "whsec_MfKQ9r8GKYqrTwjUPD8ILPZIo2LaLaSw";
	static final String MESSAGE_ID = "5f9c1d6e-0e0b-4f0e-8d33-6d7a7d6f3c11";
	static final String BODY = "{\"event\":\"APPROVED\",\"id\":\"Kulaklık-indirimi\"}";
	static final Instant NOW = Instant.parse("2026-11-04T10:00:00Z");

	final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
	final WebhookSender sender = new WebhookSender(Duration.ofSeconds(5), clock, true);

	@ParameterizedTest
	@ValueSource(ints = { 200, 202, 204 })
	void aSuccessfulAnswerDelivers(int status) throws IOException {
		try (WebhookReceiver receiver = WebhookReceiver.answering(status)) {
			sender.send(receiver.url(), SECRET, MESSAGE_ID, BODY);

			assertThat(receiver.calls()).singleElement().satisfies(call -> {
				assertThat(call.contentType()).isEqualTo("application/json");
				assertThat(call.id()).isEqualTo(MESSAGE_ID);
				assertThat(call.timestamp()).isEqualTo(Long.toString(NOW.getEpochSecond()));
				// What the receiver was sent is what was signed, letter for letter
				assertThat(call.body()).isEqualTo(BODY);
				assertThat(call.signature())
					.isEqualTo(WebhookSignature.sign(SECRET, call.id(), Long.parseLong(call.timestamp()), call.body()));
			});
		}
	}

	@ParameterizedTest
	@ValueSource(ints = { 301, 400, 404, 500, 503 })
	void anErrorAnswerFails(int status) throws IOException {
		try (WebhookReceiver receiver = WebhookReceiver.answering(status)) {
			assertThatThrownBy(() -> sender.send(receiver.url(), SECRET, MESSAGE_ID, BODY))
				.isInstanceOf(WebhookFailed.class)
				// It may reach a log line: it names the message and the status, nothing the receiver sent or was sent
				.hasMessageContaining(MESSAGE_ID)
				.hasMessageContaining(Integer.toString(status))
				.hasMessageNotContaining("whsec")
				.hasMessageNotContaining("Kulaklık")
				.hasMessageNotContaining("/hooks");
		}
	}

	@Test
	void aReceiverThatHangsTimesOut() throws IOException {
		WebhookSender impatient = new WebhookSender(Duration.ofMillis(300), clock, true);
		try (WebhookReceiver receiver = WebhookReceiver.hangingFor(Duration.ofSeconds(2))) {
			long start = System.nanoTime();

			assertThatThrownBy(() -> impatient.send(receiver.url(), SECRET, MESSAGE_ID, BODY))
				.isInstanceOf(WebhookFailed.class)
				.hasMessageContaining(MESSAGE_ID);

			assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));
		}
	}

	@Test
	void aReceiverThatIsDownFails() throws IOException {
		int port;
		try (ServerSocket closed = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
			port = closed.getLocalPort();
		}

		assertThatThrownBy(() -> sender.send(URI.create("http://127.0.0.1:" + port + "/hooks/approval"), SECRET,
				MESSAGE_ID, BODY))
			.isInstanceOf(WebhookFailed.class)
			.hasMessageContaining(MESSAGE_ID)
			.hasMessageNotContaining("/hooks");
	}

	@Test
	void anAnswerIsEnoughWithoutTheEndOfItsBody() throws IOException {
		WebhookSender impatient = new WebhookSender(Duration.ofMillis(300), clock, true);
		try (WebhookReceiver receiver = WebhookReceiver.stallingInTheBodyFor(Duration.ofSeconds(2))) {
			long start = System.nanoTime();

			impatient.send(receiver.url(), SECRET, MESSAGE_ID, BODY);

			assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));
		}
	}
}

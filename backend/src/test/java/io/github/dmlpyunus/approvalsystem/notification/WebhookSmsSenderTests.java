package io.github.dmlpyunus.approvalsystem.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * The SMS webhook: one POST of the number and the text as JSON, which a 2xx answer takes. It is tried against a
 * receiver on a port of its own that answers as each test tells it to.
 */
class WebhookSmsSenderTests {

	static final String PHONE = "+905550000014";

	/** A text with what JSON has to escape: quotes, a backslash, a line break, and letters beyond ASCII. */
	static final String TEXT = "Onayınızı bekleyen talep: \"Bakım\" \\ duyurusu.\nDuyuru, son tarih 7 Kasım 2026 10:00 (UTC). "
			+ "http://localhost:4200/approvals/5f9c1d6e";

	static final String TOKEN = "sms_token_6JmV0cE2xQ";

	static final Duration TIMEOUT = Duration.ofSeconds(5);

	@ParameterizedTest
	@ValueSource(ints = { 200, 201, 202, 204 })
	void theNumberAndTheTextArePostedAsJson(int status) throws IOException {
		try (Receiver receiver = Receiver.answering(status)) {
			new WebhookSmsSender(receiver.url(), "", TIMEOUT).send(PHONE, TEXT);

			assertThat(receiver.calls()).singleElement().satisfies(call -> {
				assertThat(call.method()).isEqualTo("POST");
				assertThat(call.contentType()).isEqualTo("application/json");
				// exactly the two, and the text as it was handed over, letter for letter
				Map<String, Object> body = JsonMapper.shared().readValue(call.body(), new TypeReference<>() {
				});
				assertThat(body).containsOnly(entry("to", PHONE), entry("text", TEXT));
			});
		}
	}

	@Test
	void theTokenGoesOnlyWhenItIsSet() throws IOException {
		try (Receiver receiver = Receiver.answering(204)) {
			new WebhookSmsSender(receiver.url(), TOKEN, TIMEOUT).send(PHONE, TEXT);
			new WebhookSmsSender(receiver.url(), "", TIMEOUT).send(PHONE, TEXT);

			assertThat(receiver.calls()).extracting(Call::authorization).containsExactly("Bearer " + TOKEN, null);
		}
	}

	@ParameterizedTest
	@ValueSource(ints = { 301, 400, 401, 429, 500, 503 })
	void anAnswerThatIsNot2xxThrows(int status) throws IOException {
		try (Receiver receiver = Receiver.answering(status)) {
			WebhookSmsSender sender = new WebhookSmsSender(receiver.url(), TOKEN, TIMEOUT);

			assertThatThrownBy(() -> sender.send(PHONE, TEXT)).isInstanceOf(RuntimeException.class)
				.hasMessageContaining(Integer.toString(status))
				.satisfies(WebhookSmsSenderTests::tellsNothingItWasGiven);
		}
	}

	@Test
	void aWebhookThatDoesNotAnswerInTimeThrows() throws IOException {
		try (Receiver receiver = Receiver.holding()) {
			WebhookSmsSender impatient = new WebhookSmsSender(receiver.url(), TOKEN, Duration.ofMillis(300));
			long start = System.nanoTime();

			assertThatThrownBy(() -> impatient.send(PHONE, TEXT)).isInstanceOf(RuntimeException.class)
				.satisfies(WebhookSmsSenderTests::tellsNothingItWasGiven);

			assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
			assertThat(receiver.calls()).hasSize(1);
		}
	}

	@Test
	void aWebhookThatIsDownThrows() throws IOException {
		WebhookSmsSender sender = new WebhookSmsSender("http://127.0.0.1:" + closedPort() + "/sms", TOKEN, TIMEOUT);

		assertThatThrownBy(() -> sender.send(PHONE, TEXT)).isInstanceOf(RuntimeException.class)
			.satisfies(WebhookSmsSenderTests::tellsNothingItWasGiven);
	}

	@Test
	void anAddressThatIsNotHttpIsRefusedNamingTheVariable() {
		// sms_gateway is a name that the JDK's client does not take as a host, and would refuse at every text
		for (String url : List.of("ftp://sms.example.com/send", "sms.example.com/send", "mailto:sms@example.com",
				"http://", "https:///send", "http://sms example.com/send", "http://sms_gateway/send")) {
			assertThatIllegalArgumentException().as(url)
				.isThrownBy(() -> new WebhookSmsSender(url, TOKEN, TIMEOUT))
				.withMessageContaining("SMS_WEBHOOK_URL")
				// the value may hold a key of the provider's
				.withMessageNotContaining(url);
		}
		// what is taken: http and https, with a host, a port and a query if need be
		for (String url : List.of("http://sms-gateway:8080/send", "https://sms.example.com/v1/messages?account=7",
				"HTTPS://SMS.EXAMPLE.COM/send")) {
			new WebhookSmsSender(url, "", TIMEOUT);
		}
	}

	@Test
	void theWebhookIsTheSenderOnlyWhileItsAddressIsSet() {
		// with Spring Boot's conversions, which read 10s as a Duration
		ApplicationContextRunner context = new ApplicationContextRunner()
			.withInitializer(started -> started.getBeanFactory()
				.setConversionService(ApplicationConversionService.getSharedInstance()))
			.withUserConfiguration(WebhookSmsSender.class);

		context.run(started -> assertThat(started).hasNotFailed().doesNotHaveBean(SmsSender.class));
		context.withPropertyValues("app.notifications.sms.webhook-url=")
			.run(started -> assertThat(started).hasNotFailed().doesNotHaveBean(SmsSender.class));
		context.withPropertyValues("app.notifications.sms.webhook-url=https://sms.example.com/send")
			.run(started -> assertThat(started).hasSingleBean(SmsSender.class)
				.getBean(SmsSender.class)
				.isInstanceOf(WebhookSmsSender.class));
		// an address that is not one stops the start, and says which variable to look at
		context.withPropertyValues("app.notifications.sms.webhook-url=ftp://sms.example.com/send").run(started -> {
			assertThat(started).hasFailed();
			assertThat(started.getStartupFailure()).rootCause().hasMessageContaining("SMS_WEBHOOK_URL");
		});
	}

	/** A failure may reach a log line and the table: it names neither the token, nor the number, nor the text. */
	private static void tellsNothingItWasGiven(Throwable failure) {
		List<String> messages = new ArrayList<>();
		for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
			messages.add(String.valueOf(cause.getMessage()));
		}
		assertThat(messages).allSatisfy(message -> assertThat(message).doesNotContain(TOKEN)
			.doesNotContain(PHONE)
			.doesNotContain("Bakım"));
		assertThat(failure.getMessage()).doesNotContain("/sms").doesNotContain("127.0.0.1");
	}

	private static int closedPort() throws IOException {
		try (ServerSocket closed = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
			return closed.getLocalPort();
		}
	}

	/** What one call carried. */
	record Call(String method, String contentType, String authorization, String body) {
	}

	/**
	 * A receiver on a port of its own, which keeps every call it gets and answers it with a status, or holds the answer
	 * back until it is closed. Every call is answered on a thread of its own.
	 */
	static final class Receiver implements AutoCloseable {

		private final List<Call> calls = new CopyOnWriteArrayList<>();
		private final CountDownLatch closing = new CountDownLatch(1);
		private final ExecutorService handlers = Executors.newVirtualThreadPerTaskExecutor();
		private final HttpServer server;

		private Receiver(int status, boolean hold) throws IOException {
			server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
			server.setExecutor(handlers);
			server.createContext("/sms", exchange -> {
				try (exchange) {
					calls.add(new Call(exchange.getRequestMethod(),
							exchange.getRequestHeaders().getFirst("Content-Type"),
							exchange.getRequestHeaders().getFirst("Authorization"),
							new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
					if (hold) {
						closing.await(10, TimeUnit.SECONDS);
					}
					exchange.sendResponseHeaders(status, -1);
				}
				catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			});
			server.start();
		}

		static Receiver answering(int status) throws IOException {
			return new Receiver(status, false);
		}

		/** Answers 204 when it is closed, and not before. */
		static Receiver holding() throws IOException {
			return new Receiver(204, true);
		}

		String url() {
			return "http://127.0.0.1:" + server.getAddress().getPort() + "/sms";
		}

		List<Call> calls() {
			return calls;
		}

		@Override
		public void close() {
			closing.countDown();
			server.stop(0);
			handlers.shutdownNow();
		}
	}
}

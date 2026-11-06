package io.github.dmlpyunus.approvalsystem.notification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

/**
 * Sends every SMS through the provider's webhook at {@code SMS_WEBHOOK_URL}, while it is set: one {@code POST} of
 * {@code {"to": "+90…", "text": "…"}}, which a 2xx answer takes. {@code SMS_WEBHOOK_TOKEN}, when it is set, goes as
 * {@code Authorization: Bearer <token>}. A provider that speaks another protocol is reached by a {@link SmsSender} of
 * one's own, marked {@code @Primary}, which takes this one's place.
 * <p>
 * The webhook has {@code app.notifications.sms.timeout} to answer, connecting included. The answer is its status: the
 * body is never read. A failure names neither the address, which may hold a key of the provider's, nor the token, the
 * number or the text: it reaches a log line and the table.
 */
@Component
@Conditional(WebhookSmsSender.UrlSet.class)
class WebhookSmsSender implements SmsSender {

	static final String URL = "app.notifications.sms.webhook-url";

	/** What the webhook is sent. */
	private record Body(String to, String text) {
	}

	/** Thrown when the webhook did not take a text. */
	static final class NotSent extends RuntimeException {

		NotSent(String message) {
			super(message);
		}

		NotSent(String message, Throwable cause) {
			super(message, cause);
		}
	}

	private final URI url;
	private final String authorization;
	private final Duration timeout;
	private final HttpClient client;

	/**
	 * @param url the webhook's address, {@code http} or {@code https}
	 * @param token what goes as the bearer token, or blank for none
	 * @param timeout how long the webhook has to answer, connecting included
	 * @throws IllegalArgumentException when the address is not one, naming {@code SMS_WEBHOOK_URL}
	 */
	WebhookSmsSender(@Value("${" + URL + "}") String url, @Value("${app.notifications.sms.webhook-token:}") String token,
			@Value("${app.notifications.sms.timeout:10s}") Duration timeout) {
		this.url = webAddress(url);
		this.authorization = token == null || token.isBlank() ? null : "Bearer " + token.strip();
		this.timeout = timeout;
		this.client = HttpClient.newBuilder()
			// one POST: HTTP/2 would offer a cleartext receiver an upgrade that some cannot take
			.version(HttpClient.Version.HTTP_1_1)
			.connectTimeout(timeout)
			// a redirect is an answer that is not 2xx
			.followRedirects(HttpClient.Redirect.NEVER)
			.build();
	}

	/**
	 * @throws NotSent when the webhook answers with a status other than 2xx, does not answer in time, or cannot be
	 * reached
	 */
	@Override
	public void send(String phoneNumber, String text) {
		HttpRequest.Builder request = HttpRequest.newBuilder(url)
			.timeout(timeout)
			.header("Content-Type", "application/json")
			.POST(BodyPublishers.ofString(JsonMapper.shared().writeValueAsString(new Body(phoneNumber, text))));
		if (authorization != null) {
			request.header("Authorization", authorization);
		}
		int status;
		try {
			status = statusOf(request.build());
		}
		catch (HttpTimeoutException e) {
			throw new NotSent("The SMS webhook did not answer in time", e);
		}
		catch (IOException e) {
			// the JDK's own text may name the host, so the message gives only the kind of failure
			throw new NotSent("The SMS webhook could not be reached: " + e.getClass().getSimpleName(), e);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new NotSent("The SMS webhook call was interrupted", e);
		}
		if (status / 100 != 2) {
			throw new NotSent("The SMS webhook answered " + status);
		}
	}

	private int statusOf(HttpRequest request) throws IOException, InterruptedException {
		HttpResponse<InputStream> response = client.send(request, BodyHandlers.ofInputStream());
		// closing the body ends the exchange without reading it
		response.body().close();
		return response.statusCode();
	}

	/**
	 * The webhook's address: absolute, {@code http} or {@code https}, with a host that the JDK's client takes, which a
	 * name with an underscore, such as {@code sms_gateway}, is not. What the client would refuse at every text is
	 * refused here, at the start.
	 */
	private static URI webAddress(String value) {
		try {
			URI uri = new URI(value.strip());
			String scheme = uri.getScheme();
			if (scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
					&& uri.getHost() != null) {
				HttpRequest.newBuilder(uri);
				return uri;
			}
		}
		catch (URISyntaxException | IllegalArgumentException e) {
			// worded below, without the value, which may hold a key
		}
		throw new IllegalArgumentException("SMS_WEBHOOK_URL must be an absolute http or https URL with a host name, "
				+ "such as https://sms.example.net/send");
	}

	/** Whether the installation has a webhook address: one that is not blank. */
	static final class UrlSet implements Condition {

		@Override
		public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
			return !context.getEnvironment().getProperty(URL, "").isBlank();
		}
	}
}

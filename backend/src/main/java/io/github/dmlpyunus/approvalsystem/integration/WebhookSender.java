package io.github.dmlpyunus.approvalsystem.integration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;

/**
 * Makes the call of a webhook: one POST of the body to the receiver's address, signed, which the receiver answers with
 * a 2xx status to say it has the message. Anything else is a failure, and sending it again is up to the caller: this
 * class tries once.
 * <p>
 * The receiver has {@code timeout} to answer, connecting included. The answer is its status: the body is never read,
 * so a receiver that stalls in it, or sends one without end, does not hold the call up past the status.
 * <p>
 * Every address the receiver's host resolves to is looked at first, and the webhook is not sent when any of them is
 * one that {@link WebhookAddress} refuses, unless {@code app.webhooks.allow-private} is set.
 */
@Component
class WebhookSender {

	private final HttpClient client;
	private final Duration timeout;
	private final Clock clock;
	private final boolean allowPrivate;
	private final WebhookAddress.Resolver resolver;

	/**
	 * @param timeout how long a receiver has to answer, connecting included: {@code app.webhooks.timeout}
	 * @param allowPrivate whether a webhook may go to a private address: {@code app.webhooks.allow-private}
	 */
	@Autowired
	WebhookSender(@Value("${app.webhooks.timeout:10s}") Duration timeout, Clock clock,
			@Value("${app.webhooks.allow-private:false}") boolean allowPrivate) {
		this(timeout, clock, allowPrivate, InetAddress::getAllByName);
	}

	/** @param resolver how the receiver's host is resolved, for a test that must not ask the network */
	WebhookSender(Duration timeout, Clock clock, boolean allowPrivate, WebhookAddress.Resolver resolver) {
		this.timeout = timeout;
		this.clock = clock;
		this.allowPrivate = allowPrivate;
		this.resolver = resolver;
		this.client = HttpClient.newBuilder()
			// A webhook is one POST. HTTP/2 would offer a cleartext receiver an upgrade that some cannot take
			.version(HttpClient.Version.HTTP_1_1)
			.connectTimeout(timeout)
			// A redirect is an answer that is not 2xx
			.followRedirects(HttpClient.Redirect.NEVER)
			.build();
	}

	/**
	 * Delivers a message with the headers of the Standard Webhooks scheme: {@code webhook-id},
	 * {@code webhook-timestamp}, the Unix time in seconds of this attempt, and {@code webhook-signature}, see
	 * {@link WebhookSignature}.
	 *
	 * @param secret the signing secret of the receiver's system
	 * @param messageId what the message is called, the same on every attempt to deliver it, so that a receiver can
	 * tell it has seen it
	 * @param body the JSON text to send
	 * @throws WebhookFailed when the receiver's address is a private one and that is not allowed, the receiver answers
	 * with a status other than 2xx, does not answer in time, or cannot be reached. Its message never repeats the
	 * address, the body or the signature.
	 */
	void send(URI url, String secret, String messageId, String body) {
		if (!allowPrivate && WebhookAddress.reachesPrivate(url.getHost().replaceAll("^\\[|]$", ""), resolver)) {
			throw new WebhookFailed("Webhook " + messageId + " was not sent: its address is a private one");
		}
		long timestamp = clock.instant().getEpochSecond();
		HttpRequest request = HttpRequest.newBuilder(url)
			.timeout(timeout)
			.header("Content-Type", "application/json")
			.header("webhook-id", messageId)
			.header("webhook-timestamp", Long.toString(timestamp))
			.header("webhook-signature", WebhookSignature.sign(secret, messageId, timestamp, body))
			.POST(BodyPublishers.ofString(body))
			.build();
		int status;
		try {
			status = statusOf(request);
		}
		catch (HttpTimeoutException e) {
			throw new WebhookFailed("Webhook " + messageId + " got no answer in time", e);
		}
		catch (IOException e) {
			// The message carries only the request id and the kind of failure. The cause is chained for diagnosis, and
			// keeps the JDK's own text, which may name the host
			throw new WebhookFailed("Webhook " + messageId + " could not be sent: " + e.getClass().getSimpleName(), e);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new WebhookFailed("Webhook " + messageId + " was interrupted", e);
		}
		if (status / 100 != 2) {
			throw new WebhookFailed("Webhook " + messageId + " was answered with " + status);
		}
	}

	private int statusOf(HttpRequest request) throws IOException, InterruptedException {
		HttpResponse<InputStream> response = client.send(request, BodyHandlers.ofInputStream());
		// Closing the body ends the exchange without reading it
		response.body().close();
		return response.statusCode();
	}
}

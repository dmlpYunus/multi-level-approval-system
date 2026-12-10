package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;

/** Which addresses a webhook may not go to, told from literal addresses and a resolver of the test's own. */
class WebhookAddressTest {

	@ParameterizedTest
	@ValueSource(strings = { "127.0.0.1", "::1", "10.1.2.3", "172.16.0.1", "192.168.1.1", "169.254.169.254", "fe80::1",
			"fd00::1", "100.64.0.1", "0.0.0.0", "224.0.0.1", "ff02::1", "0.1.2.3", "100.127.255.254" })
	void anAddressInsideTheNetworkIsRefused(String literal) throws UnknownHostException {
		assertThat(WebhookAddress.isPrivate(InetAddress.getByName(literal))).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "93.184.216.34", "2606:2800:220:1::1", "8.8.8.8", "100.63.255.255", "100.128.0.1",
			"172.32.0.1" })
	void anAddressOutsideItIsAllowed(String literal) throws UnknownHostException {
		assertThat(WebhookAddress.isPrivate(InetAddress.getByName(literal))).isFalse();
	}

	@Test
	void aHostThatResolvesToOnePublicAndOnePrivateAddressIsRefused() {
		WebhookAddress.Resolver both = host -> new InetAddress[] { InetAddress.getByName("93.184.216.34"),
				InetAddress.getByName("10.0.0.5") };
		WebhookAddress.Resolver publicOnly = host -> new InetAddress[] { InetAddress.getByName("93.184.216.34") };

		assertThat(WebhookAddress.reachesPrivate("hooks.example.com", both)).isTrue();
		assertThat(WebhookAddress.reachesPrivate("hooks.example.com", publicOnly)).isFalse();
	}

	@Test
	void aHostThatDoesNotResolveIsLeftToTheCall() {
		assertThat(WebhookAddress.reachesPrivate("nowhere.invalid", host -> {
			throw new UnknownHostException(host);
		})).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://127.0.0.1:9000/hook", "http://[::1]:8080/hook", "http://10.1.2.3/x",
			"http://169.254.169.254/latest/meta-data", "http://localhost:8080/hook", "http://LOCALHOST/hook",
			"http://gate.localhost/hook", "http://[fd00::1]/hook", "http://100.64.0.1/hook" })
	void aLiteralPrivateAddressIsRefusedWhenSaved(String address) {
		assertThat(WebhookAddress.isPrivateLiteral(URI.create(address))).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://example.com/hook", "http://93.184.216.34/hook",
			"http://[2606:2800:220:1::1]/hook", "http://orders.internal/approval" })
	void anyOtherAddressIsLeftToTheSend(String address) {
		assertThat(WebhookAddress.isPrivateLiteral(URI.create(address))).isFalse();
	}

	@Test
	void theSenderPostsNothingToAHostThatResolvesToAPrivateAddress() {
		WebhookSender sender = new WebhookSender(Duration.ofSeconds(1), Clock.systemUTC(), false,
				host -> new InetAddress[] { InetAddress.getByName("93.184.216.34"), InetAddress.getByName("10.0.0.5") });

		assertThatThrownBy(() -> sender.send(URI.create("http://hooks.example.com:9/hook"), "whsec_x", "m-1", "{}"))
			.isInstanceOf(WebhookFailed.class)
			.hasMessageContaining("m-1")
			.hasMessageNotContaining("hooks.example.com")
			.hasMessageNotContaining("10.0.0.5");
	}
}

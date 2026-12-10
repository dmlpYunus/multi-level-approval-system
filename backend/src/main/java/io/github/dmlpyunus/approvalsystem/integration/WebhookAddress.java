package io.github.dmlpyunus.approvalsystem.integration;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Which addresses a webhook may not go to: the machine the gate runs on, the networks around it and the ranges that
 * are never a receiver on the internet. A webhook address is typed in by an admin, and the gate calls it from inside
 * its own network, so without this an address such as {@code http://169.254.169.254/} would make the gate fetch
 * what only the gate can reach.
 * <p>
 * Refused are the loopback, the site-local ({@code 10/8}, {@code 172.16/12}, {@code 192.168/16}), the link-local
 * ({@code 169.254/16}, {@code fe80::/10}), the unique local ({@code fc00::/7}), the shared address space of carrier
 * grade NAT ({@code 100.64/10}), {@code 0/8}, the wildcard and the multicast addresses.
 * {@code app.webhooks.allow-private} lifts the whole rule, for a gate whose receivers are on its own network.
 */
final class WebhookAddress {

	/** Finds the addresses of a host. {@link InetAddress#getAllByName} is what the gate uses. */
	@FunctionalInterface
	interface Resolver {

		InetAddress[] resolve(String host) throws UnknownHostException;
	}

	private static final Pattern IPV4_LITERAL = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}");

	private WebhookAddress() {
	}

	/** Whether the gate may not call this address. */
	static boolean isPrivate(InetAddress address) {
		if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isSiteLocalAddress()
				|| address.isLinkLocalAddress() || address.isMulticastAddress()) {
			return true;
		}
		byte[] bytes = address.getAddress();
		if (address instanceof Inet4Address) {
			int first = bytes[0] & 0xFF;
			int second = bytes[1] & 0xFF;
			// 0/8 and 100.64/10
			return first == 0 || first == 100 && (second & 0xC0) == 0x40;
		}
		// fc00::/7
		return (bytes[0] & 0xFE) == 0xFC;
	}

	/**
	 * Whether a host is, or resolves to, an address the gate may not call. One refused address among several is
	 * enough, as the client may connect to any of them. A host that does not resolve is not refused here: the call to
	 * it fails by itself.
	 */
	static boolean reachesPrivate(String host, Resolver resolver) {
		InetAddress[] addresses;
		try {
			addresses = resolver.resolve(host);
		}
		catch (UnknownHostException e) {
			return false;
		}
		for (InetAddress address : addresses) {
			if (isPrivate(address)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether the address names itself as one the gate may not call, which can be told with no lookup: a literal IP
	 * address, {@code localhost}, or a name under it. A name that resolves to a private address is caught when the
	 * webhook is sent, see {@link WebhookSender}.
	 */
	static boolean isPrivateLiteral(URI address) {
		String host = address.getHost();
		if (host == null) {
			return false;
		}
		String lower = host.toLowerCase(Locale.ROOT);
		if (lower.equals("localhost") || lower.endsWith(".localhost")) {
			return true;
		}
		boolean literal = lower.startsWith("[") || IPV4_LITERAL.matcher(lower).matches();
		return literal && reachesPrivate(lower.replaceAll("^\\[|]$", ""), InetAddress::getAllByName);
	}
}

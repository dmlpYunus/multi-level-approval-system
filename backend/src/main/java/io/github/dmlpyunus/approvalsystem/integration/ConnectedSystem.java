package io.github.dmlpyunus.approvalsystem.integration;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.net.URI;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A system that sends requests to the gate over HTTP. It holds the hash of the system's key, never the key, and the
 * system's webhook signing secret only as sealed by the SecretCipher.
 */
@Entity
@Table(name = "connected_system")
class ConnectedSystem {

	/** The longest name and request type. */
	static final int MAX_TEXT_LENGTH = 60;

	/** Taken by the trading demo, whose orders go to the gate without an HTTP key. */
	static final String RESERVED_CODE = "trade-order";

	private static final Pattern CODE = Pattern.compile("[a-z][a-z0-9-]{1,39}");

	@Id
	private UUID id;

	private String name;

	private String requestType;

	private String code;

	private String webhookUrl;

	private String keyHash;

	private String webhookSecret;

	private boolean active;

	private Instant createdAt;

	protected ConnectedSystem() {
		// for JPA
	}

	private ConnectedSystem(UUID id, String name, String requestType, String code, URI webhookUrl, String keyHash,
			String webhookSecret, Instant createdAt) {
		this.id = id;
		this.name = name;
		this.requestType = requestType;
		this.code = code;
		this.webhookUrl = webhookUrl == null ? null : webhookUrl.toString();
		this.keyHash = keyHash;
		this.webhookSecret = webhookSecret;
		this.active = true;
		this.createdAt = createdAt;
	}

	/**
	 * Registers a system. The name is what the system is called, such as "Online mağaza", and the request type what
	 * its requests are called for an approver, such as "Fiyat değişikliği". The code is what the requests are filed
	 * under, such as {@code price-change}, and never changes. The system's key comes as its hash, see
	 * {@link SystemKey#hash(String)}, and its webhook signing secret as sealed by the SecretCipher.
	 *
	 * @param webhookUrl where the outcomes go, or null when the system asks for them instead
	 */
	static ConnectedSystem register(UUID id, String name, String requestType, String code, URI webhookUrl,
			String keyHash, String sealedSecret, Instant now) {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(keyHash, "keyHash");
		Objects.requireNonNull(sealedSecret, "sealedSecret");
		Objects.requireNonNull(now, "now");
		if (isNotText(name)) {
			throw new IllegalArgumentException(
					"The name must have 1 to " + MAX_TEXT_LENGTH + " characters, not only spaces");
		}
		if (isNotText(requestType)) {
			throw new IllegalArgumentException(
					"The request type must have 1 to " + MAX_TEXT_LENGTH + " characters, not only spaces");
		}
		if (code == null || !CODE.matcher(code).matches()) {
			throw new IllegalArgumentException("The code must have 2 to 40 characters: lower-case letters, digits and "
					+ "hyphens, starting with a letter, such as price-change");
		}
		if (code.equals(RESERVED_CODE)) {
			throw new IllegalArgumentException("The code " + RESERVED_CODE + " is reserved for the trading demo");
		}
		if (webhookUrl != null && !isWebAddress(webhookUrl)) {
			throw new IllegalArgumentException(
					"The webhook address must be an absolute http or https address with a host");
		}
		return new ConnectedSystem(id, name, requestType, code, webhookUrl, keyHash, sealedSecret, now);
	}

	private static boolean isNotText(String text) {
		return text == null || text.isBlank() || text.length() > MAX_TEXT_LENGTH;
	}

	/**
	 * An address with a scheme that is http or https, and a host to call. A relative address has no scheme at all, and
	 * {@code http:foo}, {@code https:///hooks} and {@code http:/hooks} have no host.
	 */
	private static boolean isWebAddress(URI address) {
		String scheme = address.getScheme();
		return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) && address.getHost() != null;
	}

	/** A closed system's key is refused. The system keeps its code, and its pending requests go on. */
	void close() {
		active = false;
	}

	UUID id() {
		return id;
	}

	String name() {
		return name;
	}

	String requestType() {
		return requestType;
	}

	String code() {
		return code;
	}

	/** Where the outcomes of the system's requests go, or null. */
	URI webhookUrl() {
		return webhookUrl == null ? null : URI.create(webhookUrl);
	}

	/** The webhook signing secret as sealed by the SecretCipher. */
	String sealedSecret() {
		return webhookSecret;
	}

	boolean active() {
		return active;
	}

	Instant createdAt() {
		return createdAt;
	}
}

package io.github.dmlpyunus.approvalsystem.integration;

import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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

	/** The longest name and the longest request type, in either language. */
	static final int MAX_TEXT_LENGTH = 60;

	/** Taken by the trading demo, whose orders go to the gate without an HTTP key. */
	static final String RESERVED_CODE = "trade-order";

	/**
	 * What a code looks like: 2 to 40 characters, lower-case letters, digits and hyphens, the first a letter. A
	 * constant so that the request bodies of the admin screen can use it in an annotation.
	 */
	static final String CODE_FORMAT = "[a-z][a-z0-9-]{1,39}";

	/** Text without a NUL character: JSON allows it, and PostgreSQL's TEXT takes none. */
	static final String NO_NUL = "[^\\x00]*";

	private static final Pattern CODE = Pattern.compile(CODE_FORMAT);

	@Id
	private UUID id;

	private String name;

	private String requestTypeTr;

	private String requestTypeEn;

	private String code;

	private String webhookUrl;

	private String keyHash;

	private String webhookSecret;

	private boolean active;

	private Instant createdAt;

	protected ConnectedSystem() {
		// for JPA
	}

	private ConnectedSystem(UUID id, String name, String requestTypeTr, String requestTypeEn, String code,
			URI webhookUrl, String keyHash, String webhookSecret, Instant createdAt) {
		this.id = id;
		this.name = name;
		this.requestTypeTr = requestTypeTr;
		this.requestTypeEn = requestTypeEn;
		this.code = code;
		this.webhookUrl = webhookUrl == null ? null : webhookUrl.toString();
		this.keyHash = keyHash;
		this.webhookSecret = webhookSecret;
		this.active = true;
		this.createdAt = createdAt;
	}

	/**
	 * Registers a system. The name is what the system is called, such as "Online mağaza", and is never translated.
	 * The request type is what its requests are called for an approver, in Turkish and in English, such as "Fiyat
	 * değişikliği" and "Price change": at least one of the two is given, and a blank one counts as not given. The
	 * code is what the requests are filed under, such as {@code price-change}, and never changes. The system's key
	 * comes as its hash, see {@link SystemKey#hash(String)}, and its webhook signing secret as sealed by the
	 * SecretCipher.
	 *
	 * @param requestTypeTr the request type in Turkish, or null
	 * @param requestTypeEn the request type in English, or null
	 * @param webhookUrl where the outcomes go, or null when the system asks for them instead
	 * @throws IllegalArgumentException when something is not valid, such as neither request type given
	 */
	static ConnectedSystem register(UUID id, String name, String requestTypeTr, String requestTypeEn, String code,
			URI webhookUrl, String keyHash, String sealedSecret, Instant now) {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(keyHash, "keyHash");
		Objects.requireNonNull(sealedSecret, "sealedSecret");
		Objects.requireNonNull(now, "now");
		requireRegistrable(name, requestTypeTr, requestTypeEn, code, webhookUrl);
		return new ConnectedSystem(id, name, requestTypeOrNull(requestTypeTr), requestTypeOrNull(requestTypeEn), code,
				webhookUrl, keyHash, sealedSecret, now);
	}

	/**
	 * Fails unless a system can be registered with these details, as {@link #register} checks them, without making one:
	 * for a check that comes before anything else is asked of the admin.
	 *
	 * @throws IllegalArgumentException when something is not valid, such as neither request type given
	 */
	static void requireRegistrable(String name, String requestTypeTr, String requestTypeEn, String code,
			URI webhookUrl) {
		requireName(name);
		requireARequestType(requestTypeOrNull(requestTypeTr), requestTypeOrNull(requestTypeEn));
		if (code == null || !CODE.matcher(code).matches()) {
			throw new IllegalArgumentException("The code must have 2 to 40 characters: lower-case letters, digits and "
					+ "hyphens, starting with a letter, such as price-change");
		}
		if (code.equals(RESERVED_CODE)) {
			throw new IllegalArgumentException("The code " + RESERVED_CODE + " is reserved for the trading demo");
		}
		requireWebhookAddress(webhookUrl);
	}

	/** The one rule for what a system is called, in a registration and in a change. */
	private static void requireName(String name) {
		if (isNotText(name)) {
			throw new IllegalArgumentException(
					"The name must have 1 to " + MAX_TEXT_LENGTH + " characters, not only spaces");
		}
	}

	/** A request type as it is kept: null when it is not given, which is also what a blank one is. */
	private static String requestTypeOrNull(String requestType) {
		return requestType == null || requestType.isBlank() ? null : requestType;
	}

	/** The one rule for what its requests are called, in a registration and in a change: one name at least. */
	private static void requireARequestType(String requestTypeTr, String requestTypeEn) {
		boolean tooLong = requestTypeTr != null && requestTypeTr.length() > MAX_TEXT_LENGTH
				|| requestTypeEn != null && requestTypeEn.length() > MAX_TEXT_LENGTH;
		if (tooLong || requestTypeTr == null && requestTypeEn == null) {
			throw new IllegalArgumentException("Give the request type in Turkish, in English or both, each of at most "
					+ MAX_TEXT_LENGTH + " characters");
		}
	}

	/**
	 * The one rule for where the outcomes go, in a registration and in a change: an http or https address with a host,
	 * without a user name or a password, and nothing more. Where the host is, inside the network or outside, is for the
	 * admin to say: the systems an approval gate serves are usually internal services. A user name or a password in the
	 * address would never be sent, as the HTTP client takes none from an address, and would be shown on the list of
	 * systems and kept in the audit trail for good; a receiver knows the gate by the signature of its webhooks.
	 */
	private static void requireWebhookAddress(URI webhookUrl) {
		if (webhookUrl == null) {
			return;
		}
		if (!isWebAddress(webhookUrl)) {
			throw new IllegalArgumentException(
					"The webhook address must be an absolute http or https address with a host");
		}
		// an @ with nothing before it is a user too: the address has an empty one
		if (webhookUrl.getRawUserInfo() != null) {
			throw new IllegalArgumentException("The webhook address must have no user name or password");
		}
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

	/** An admin opens the system again: the key it has, which stayed, is accepted again. */
	void reopen() {
		active = true;
	}

	/**
	 * Gives the system the name, the two request types and the webhook address given, and says what changed: a
	 * {@link Change} for each of {@code name}, {@code requestTypeTr}, {@code requestTypeEn} and {@code webhookUrl}
	 * that is not what it was, in that order, with the values as text and null for a request type or an address that
	 * was not there, or is not now. It is empty when nothing changed. The code is not among them, it never changes.
	 * The values are checked as a registration checks them, and the system keeps what it had when one of them is not
	 * valid.
	 *
	 * @param requestTypeTr the request type in Turkish, or null; a blank one is stored as null
	 * @param requestTypeEn the request type in English, or null; a blank one is stored as null
	 * @param webhookUrl where the outcomes go, or null when the system asks for them instead
	 * @throws IllegalArgumentException when the name is blank or too long, neither request type is given or one is too
	 * long, or the address is no http or https address with a host, or has a user name or a password
	 */
	List<Change> change(String name, String requestTypeTr, String requestTypeEn, URI webhookUrl) {
		requireName(name);
		String typeTr = requestTypeOrNull(requestTypeTr);
		String typeEn = requestTypeOrNull(requestTypeEn);
		requireARequestType(typeTr, typeEn);
		requireWebhookAddress(webhookUrl);
		String address = webhookUrl == null ? null : webhookUrl.toString();
		List<Change> changes = new ArrayList<>();
		changed(changes, "name", this.name, name);
		changed(changes, "requestTypeTr", this.requestTypeTr, typeTr);
		changed(changes, "requestTypeEn", this.requestTypeEn, typeEn);
		changed(changes, "webhookUrl", this.webhookUrl, address);
		this.name = name;
		this.requestTypeTr = typeTr;
		this.requestTypeEn = typeEn;
		this.webhookUrl = address;
		return changes;
	}

	/**
	 * An admin gives the system a new key and a new webhook secret together: the old key is refused from now on, and
	 * webhooks are signed with the new secret. The system keeps its code, its address and whether it is open.
	 *
	 * @param keyHash the hash of the new key, see {@link SystemKey#hash(String)}
	 * @param sealedSecret the new webhook secret as sealed by the SecretCipher
	 */
	void renewKey(String keyHash, String sealedSecret) {
		this.keyHash = Objects.requireNonNull(keyHash, "keyHash");
		this.webhookSecret = Objects.requireNonNull(sealedSecret, "sealedSecret");
	}

	private static void changed(List<Change> changes, String field, String before, String after) {
		if (!Objects.equals(before, after)) {
			changes.add(new Change(field, before, after));
		}
	}

	UUID id() {
		return id;
	}

	String name() {
		return name;
	}

	/** What the system's requests are called in Turkish, or null when that is not given. */
	String requestTypeTr() {
		return requestTypeTr;
	}

	/** What the system's requests are called in English, or null when that is not given. */
	String requestTypeEn() {
		return requestTypeEn;
	}

	String code() {
		return code;
	}

	/** Where the outcomes of the system's requests go, or null. */
	URI webhookUrl() {
		return webhookUrl == null ? null : URI.create(webhookUrl);
	}

	/** The SHA-256 of the system's key, see {@link SystemKey#hash(String)}. */
	String keyHash() {
		return keyHash;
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

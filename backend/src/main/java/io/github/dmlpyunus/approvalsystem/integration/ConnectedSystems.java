package io.github.dmlpyunus.approvalsystem.integration;

import io.github.dmlpyunus.approvalsystem.secrets.SecretCipher;
import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Registers the systems that send requests to the gate, tells which system a key belongs to, what the requests of each
 * system are called, and where their outcomes go. Registering records nothing in the audit trail: what an admin does
 * with systems, connecting one included, is {@link SystemAdministration}, which is the way in for an admin and does.
 */
@Service
@Transactional(readOnly = true)
public class ConnectedSystems {

	/**
	 * What PostgreSQL calls the unique key of the code, which V13 declares with a {@code UNIQUE} on the column. The
	 * table has two more, the id's and the hash of the key's, and only this one is a code that is taken. If it gets a
	 * fourth, {@link #isCodeTaken} has to be told of it: {@code ConnectedSystemsTests} counts them.
	 */
	private static final String CODE_UNIQUE_KEY = "connected_system_code_key";

	/**
	 * A system as registered. This is the only time its key and its webhook secret can be read: the database keeps
	 * the key's hash and the secret sealed.
	 */
	record RegisteredSystem(UUID id, String code, String key, String webhookSecret) {

		/** Leaves the key and the secret out: a registration may end up in a log line. */
		@Override
		public String toString() {
			return "RegisteredSystem[id=" + id + ", code=" + code + "]";
		}
	}

	/**
	 * Where the outcomes of a system's requests go, and the secret they are signed with, opened again. It stays
	 * inside this module.
	 */
	record WebhookTarget(URI url, String secret) {

		/** Leaves the secret out: a target may end up in a log line. */
		@Override
		public String toString() {
			return "WebhookTarget[url=" + url + "]";
		}
	}

	private final ConnectedSystemRepository systems;
	private final SecretCipher cipher;
	private final Clock clock;

	/** {@code app.webhooks.allow-private}: whether a webhook address may be a private one. */
	@Value("${app.webhooks.allow-private:false}")
	private boolean allowPrivateWebhooks;

	ConnectedSystems(ConnectedSystemRepository systems, SecretCipher cipher, Clock clock) {
		this.systems = systems;
		this.cipher = cipher;
		this.clock = clock;
	}

	/**
	 * Registers a system, whose request type is named in Turkish, in English or both, with a key and a webhook secret
	 * made for it, and records nothing in the audit trail: {@link SystemAdministration#add} is the way in for an
	 * admin, and calls this.
	 *
	 * @throws SystemRefused when the code is taken, also by a closed system, or the webhook address is a private one
	 * @throws IllegalArgumentException when something is not valid
	 */
	@Transactional
	RegisteredSystem register(String name, String requestTypeTr, String requestTypeEn, String code, URI webhookUrl) {
		return register(UUID.randomUUID(), name, requestTypeTr, requestTypeEn, code, webhookUrl, SystemKey.generate());
	}

	/**
	 * Registers a system under an id and a key given, for the demo systems, whose keys are published. Both are the
	 * caller's to get right, so both are checked: an id that is there is not taken over, and a key has the prefix of
	 * keys.
	 *
	 * @throws SystemRefused when the code is taken, also by a closed system, or the webhook address is a private one
	 * @throws IllegalArgumentException when the id is taken, the key has no prefix, or something else is not valid
	 */
	@Transactional
	RegisteredSystem register(UUID id, String name, String requestTypeTr, String requestTypeEn, String code,
			URI webhookUrl, String key) {
		String webhookSecret = WebhookSecret.generate();
		create(id, name, requestTypeTr, requestTypeEn, code, webhookUrl, key, webhookSecret);
		return new RegisteredSystem(id, code, key, webhookSecret);
	}

	private void create(UUID id, String name, String requestTypeTr, String requestTypeEn, String code,
			URI webhookUrl, String key, String webhookSecret) {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(key, "key");
		if (!key.startsWith(SystemKey.PREFIX)) {
			// The key is not repeated: it may be a secret that is kept in another form
			throw new IllegalArgumentException("A system key starts with " + SystemKey.PREFIX);
		}
		if (systems.existsById(id)) {
			throw new IllegalArgumentException("There is a connected system " + id + " already");
		}
		requireRegistrable(name, requestTypeTr, requestTypeEn, code, webhookUrl);
		save(ConnectedSystem.register(id, name, requestTypeTr, requestTypeEn, code, webhookUrl, SystemKey.hash(key),
				cipher.encrypt(webhookSecret), clock.instant()));
	}

	/**
	 * Fails unless a system can be registered with these details, as {@link #register} checks them, without registering
	 * one: the details are valid, the webhook address is allowed and the code is free. A code that another system takes
	 * after this, at the same moment, is refused when the system is registered.
	 *
	 * @throws SystemRefused when the code is taken, also by a closed system, or the webhook address is a private one
	 * @throws IllegalArgumentException when something is not valid
	 */
	void requireRegistrable(String name, String requestTypeTr, String requestTypeEn, String code, URI webhookUrl) {
		requireAllowedWebhook(webhookUrl);
		ConnectedSystem.requireRegistrable(name, requestTypeTr, requestTypeEn, code, webhookUrl);
		if (systems.existsByCode(code)) {
			throw codeTaken();
		}
	}

	/**
	 * Refuses a webhook address that is a private one, written as a literal IP address or as {@code localhost}, unless
	 * {@code app.webhooks.allow-private} allows it. A name that resolves to one is refused when the webhook is sent.
	 *
	 * @throws SystemRefused with {@link SystemRefused.Reason#WEBHOOK_PRIVATE} when the address is refused
	 */
	void requireAllowedWebhook(URI webhookUrl) {
		if (!allowPrivateWebhooks && webhookUrl != null && WebhookAddress.isPrivateLiteral(webhookUrl)) {
			throw new SystemRefused(SystemRefused.Reason.WEBHOOK_PRIVATE, "The webhook address must not be a private "
					+ "address: the host is localhost or a loopback, private, link-local or multicast address");
		}
	}

	private void save(ConnectedSystem system) {
		try {
			systems.saveAndFlush(system);
		}
		catch (DataIntegrityViolationException e) {
			// Two systems added with the same code at the same moment both find it free, and the database lets one in
			if (isCodeTaken(e)) {
				throw codeTaken();
			}
			throw e;
		}
	}

	/**
	 * Whether what the database refused is a code that is taken: a unique key, and the code's. Hibernate reads the name
	 * of the key from PostgreSQL's message, in English, so a server that words it otherwise gives none; a unique key
	 * without a name is taken for the code's, the one a caller can collide on, as the id and the key of a system an
	 * admin adds are made here. A unique key that is named, and is another's, is not a code that is taken: it stays the
	 * database's refusal.
	 */
	static boolean isCodeTaken(DataIntegrityViolationException refusal) {
		if (refusal.getCause() instanceof ConstraintViolationException violation
				&& violation.getKind() == ConstraintKind.UNIQUE) {
			return violation.getConstraintName() == null || CODE_UNIQUE_KEY.equals(violation.getConstraintName());
		}
		return false;
	}

	private static SystemRefused codeTaken() {
		return new SystemRefused(SystemRefused.Reason.CODE_TAKEN, "This code is taken.");
	}

	/** Finds the active system a key belongs to. A closed system's key, an unknown key and a non-key find none. */
	public Optional<SystemPrincipal> authenticate(String key) {
		if (!key.startsWith(SystemKey.PREFIX)) {
			return Optional.empty();
		}
		return systems.findByKeyHash(SystemKey.hash(key))
			.filter(ConnectedSystem::active)
			.map(system -> new SystemPrincipal(system.id(), system.code()));
	}

	/**
	 * What the requests of every system are called, in both languages as the system has them, by the name of the
	 * system. Closed systems are listed too: their pending requests go on, and whoever reads one still needs to know
	 * what it is.
	 */
	public List<RequestTypeView> requestTypes() {
		return systems.findAllByOrderByNameAscCodeAsc().stream()
			.map(system -> new RequestTypeView(system.code(), system.requestTypeTr(), system.requestTypeEn(),
					system.name()))
			.toList();
	}

	/**
	 * Finds where the outcomes of the requests filed under {@code code} go. A closed system's pending requests go on,
	 * and so do their outcomes. Empty when no system has the code, or the system has no webhook address.
	 * <p>
	 * The secret is the one the system has now: whoever sends a webhook asks here each time it sends, so that a
	 * delivery that was left for later is signed with the secret of the day it is sent.
	 */
	Optional<WebhookTarget> webhookOf(String code) {
		return systems.findByCode(code)
			.filter(system -> system.webhookUrl() != null)
			.map(system -> new WebhookTarget(system.webhookUrl(), cipher.decrypt(system.sealedSecret())));
	}
}

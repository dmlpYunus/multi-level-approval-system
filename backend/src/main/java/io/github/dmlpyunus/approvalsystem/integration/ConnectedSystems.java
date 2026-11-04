package io.github.dmlpyunus.approvalsystem.integration;

import io.github.dmlpyunus.approvalsystem.secrets.SecretCipher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Registers the systems that send requests to the gate, tells which system a key belongs to, what the requests of each
 * system are called, and where their outcomes go.
 */
@Service
@Transactional(readOnly = true)
public class ConnectedSystems {

	/**
	 * A system as registered. This is the only time its key and its webhook secret can be read: the database keeps
	 * the key's hash and the secret sealed.
	 */
	public record RegisteredSystem(UUID id, String code, String key, String webhookSecret) {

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

	ConnectedSystems(ConnectedSystemRepository systems, SecretCipher cipher, Clock clock) {
		this.systems = systems;
		this.cipher = cipher;
		this.clock = clock;
	}

	/**
	 * Registers a system with a key and a webhook secret made for it.
	 *
	 * @throws IllegalArgumentException when the code is taken, also by a closed system, or something is not valid
	 */
	@Transactional
	public RegisteredSystem register(String name, String requestType, String code, URI webhookUrl) {
		return register(UUID.randomUUID(), name, requestType, code, webhookUrl, SystemKey.generate());
	}

	/** Registers a system under an id and a key given, for the demo systems, whose keys are published. */
	@Transactional
	RegisteredSystem register(UUID id, String name, String requestType, String code, URI webhookUrl, String key) {
		String webhookSecret = WebhookSecret.generate();
		ConnectedSystem system = ConnectedSystem.register(id, name, requestType, code, webhookUrl,
				SystemKey.hash(key), cipher.encrypt(webhookSecret), clock.instant());
		if (systems.existsByCode(code)) {
			throw new IllegalArgumentException("The code " + code + " is taken");
		}
		systems.save(system);
		return new RegisteredSystem(id, code, key, webhookSecret);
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
	 * What the requests of every system are called, by the name of the system. Closed systems are listed too: their
	 * pending requests go on, and whoever reads one still needs to know what it is.
	 */
	public List<RequestTypeView> requestTypes() {
		return systems.findAllByOrderByNameAscCodeAsc().stream()
			.map(system -> new RequestTypeView(system.code(), system.requestType(), system.name()))
			.toList();
	}

	/**
	 * Finds where the outcomes of the requests filed under {@code code} go. A closed system's pending requests go on,
	 * and so do their outcomes. Empty when no system has the code, or the system has no webhook address.
	 */
	Optional<WebhookTarget> webhookOf(String code) {
		return systems.findByCode(code)
			.filter(system -> system.webhookUrl() != null)
			.map(system -> new WebhookTarget(system.webhookUrl(), cipher.decrypt(system.sealedSecret())));
	}

	/** Closes a system, so that its key is refused from now on. Closing a closed system changes nothing. */
	@Transactional
	public void close(UUID id) {
		systems.findById(id)
			.orElseThrow(() -> new IllegalArgumentException("There is no connected system " + id))
			.close();
	}
}

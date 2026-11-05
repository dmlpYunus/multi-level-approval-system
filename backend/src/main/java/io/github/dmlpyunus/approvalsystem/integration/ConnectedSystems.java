package io.github.dmlpyunus.approvalsystem.integration;

import io.github.dmlpyunus.approvalsystem.audit.AdminChange;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Target;
import io.github.dmlpyunus.approvalsystem.audit.AuditAction;
import io.github.dmlpyunus.approvalsystem.secrets.SecretCipher;
import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.text.Collator;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Registers the systems that send requests to the gate, tells which system a key belongs to, what the requests of each
 * system are called, and where their outcomes go. It is also what admins do with systems: connect them, change them,
 * give them a new key, close them and open them again. Every change that is made goes to the audit trail, which records
 * it in this transaction, with the values before and after where there are some; a change that changes nothing records
 * nothing. Nothing here writes a key, the hash of one or a secret into the trail or into a message.
 * <p>
 * Whoever changes a system reads it with a lock, so admins who change the same system take turns and the trail shows
 * what each one replaced. A webhook is signed with the secret the system has when it is sent, not when the event
 * waited for it, so a delivery that is handed over again after a new key is signed with the new secret.
 * <p>
 * While the demo data is on, the two systems of the demo itself stay as shipped: their keys are published, everyone who
 * tries the demo shares them, and one visitor could otherwise close one or give it a key of their own for all the
 * others. The systems an admin adds are not among them.
 */
@Service
@Transactional(readOnly = true)
public class ConnectedSystems {

	/** What a refusal says of a demo system, as it does of the demo accounts of identity. */
	private static final String NOT_WITH_DEMO_DATA = "Not available with the demo data.";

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
	 * A system that an admin connected, as the admin sees it, with its key and its webhook secret: the only time either
	 * can be read.
	 */
	record AddedSystem(SystemAdminView system, String key, String webhookSecret) {

		/** Leaves the key and the secret out: an answer may end up in a log line. */
		@Override
		public String toString() {
			return "AddedSystem[system=" + system + "]";
		}
	}

	/** The new key and the new webhook secret of a system: the only time either can be read. */
	record RenewedKey(String key, String webhookSecret) {

		/** Leaves the key and the secret out: an answer may end up in a log line. */
		@Override
		public String toString() {
			return "RenewedKey[]";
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
	private final ApplicationEventPublisher events;
	private final Clock clock;
	private final boolean demo;

	ConnectedSystems(ConnectedSystemRepository systems, SecretCipher cipher, ApplicationEventPublisher events,
			Clock clock, @Value("${app.demo.enabled}") boolean demo) {
		this.systems = systems;
		this.cipher = cipher;
		this.events = events;
		this.clock = clock;
		this.demo = demo;
	}

	/**
	 * Registers a system with a key and a webhook secret made for it. Nothing is recorded in the audit trail, as no
	 * admin asks for it: an admin connects a system with {@link #add}.
	 *
	 * @throws SystemRefused when the code is taken, also by a closed system
	 * @throws IllegalArgumentException when something is not valid
	 */
	@Transactional
	public RegisteredSystem register(String name, String requestType, String code, URI webhookUrl) {
		return register(UUID.randomUUID(), name, requestType, code, webhookUrl, SystemKey.generate());
	}

	/**
	 * Registers a system under an id and a key given, for the demo systems, whose keys are published. Both are the
	 * caller's to get right, so both are checked: an id that is there is not taken over, and a key has the prefix of
	 * keys.
	 *
	 * @throws SystemRefused when the code is taken, also by a closed system
	 * @throws IllegalArgumentException when the id is taken, the key has no prefix, or something else is not valid
	 */
	@Transactional
	RegisteredSystem register(UUID id, String name, String requestType, String code, URI webhookUrl, String key) {
		String webhookSecret = WebhookSecret.generate();
		create(id, name, requestType, code, webhookUrl, key, webhookSecret);
		return new RegisteredSystem(id, code, key, webhookSecret);
	}

	private ConnectedSystem create(UUID id, String name, String requestType, String code, URI webhookUrl, String key,
			String webhookSecret) {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(key, "key");
		if (!key.startsWith(SystemKey.PREFIX)) {
			// The key is not repeated: it may be a secret that is kept in another form
			throw new IllegalArgumentException("A system key starts with " + SystemKey.PREFIX);
		}
		if (systems.existsById(id)) {
			throw new IllegalArgumentException("There is a connected system " + id + " already");
		}
		ConnectedSystem system = ConnectedSystem.register(id, name, requestType, code, webhookUrl, SystemKey.hash(key),
				cipher.encrypt(webhookSecret), clock.instant());
		if (systems.existsByCode(code)) {
			throw codeTaken();
		}
		return save(system);
	}

	private ConnectedSystem save(ConnectedSystem system) {
		try {
			return systems.saveAndFlush(system);
		}
		catch (DataIntegrityViolationException e) {
			// Two systems added with the same code at the same moment both found it free, and the database lets one in
			if (e.getCause() instanceof ConstraintViolationException violation
					&& violation.getKind() == ConstraintKind.UNIQUE) {
				throw codeTaken();
			}
			throw e;
		}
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
	 * <p>
	 * The secret is the one the system has now: whoever sends a webhook asks here each time it sends, so that a
	 * delivery that was left for later is signed with the secret of the day it is sent.
	 */
	Optional<WebhookTarget> webhookOf(String code) {
		return systems.findByCode(code)
			.filter(system -> system.webhookUrl() != null)
			.map(system -> new WebhookTarget(system.webhookUrl(), cipher.decrypt(system.sealedSecret())));
	}

	/**
	 * Every system, closed or not, by name in the order of the Turkish alphabet, where Ç, Ğ, İ, Ö, Ş and Ü sit beside
	 * C, G, I, O, S and U and not after Z; by code where the names are alike.
	 */
	List<SystemAdminView> all() {
		Collator turkish = Collator.getInstance(Locale.forLanguageTag("tr"));
		return systems.findAll().stream()
			.map(SystemAdminView::of)
			.sorted(Comparator.comparing(SystemAdminView::name, turkish).thenComparing(SystemAdminView::code))
			.toList();
	}

	/**
	 * Connects a system on behalf of the admin {@code adminId}, with a key and a webhook secret made for it, which are
	 * in the answer and nowhere else. The system goes into the audit trail with the values it begins with: the name,
	 * the request type, the code and, if it has one, the webhook address.
	 *
	 * @throws SystemRefused when the code is taken, also by a closed system and also by a system that is added at the
	 * same moment
	 * @throws IllegalArgumentException when something is not valid, such as the code of the trading demo, which is
	 * reserved
	 */
	@Transactional
	AddedSystem add(UUID adminId, NewSystem body) {
		String key = SystemKey.generate();
		String webhookSecret = WebhookSecret.generate();
		ConnectedSystem system = create(UUID.randomUUID(), body.name(), body.requestType(), body.code(),
				body.webhookUrl(), key, webhookSecret);
		AddedSystem added = new AddedSystem(SystemAdminView.of(system), key, webhookSecret);
		// last: the trail holds its lock until this transaction commits
		events.publishEvent(new AdminChange(adminId, AuditAction.SYSTEM_ADDED, target(system), valuesOf(system),
				system.createdAt()));
		return added;
	}

	/**
	 * Gives the system the details {@code change} asks for, on behalf of the admin {@code adminId}, and returns it as
	 * it is now. What changed goes to the audit trail; the details a system has already are no change, and record
	 * nothing. The code is not among the details: it never changes. Nor are the key and the secret.
	 *
	 * @throws SystemRefused with the demo data on, for a system of the demo itself
	 * @throws UnknownSystem when there is no such system
	 * @throws IllegalArgumentException when something is not valid
	 */
	@Transactional
	SystemAdminView change(UUID adminId, UUID id, SystemChange change) {
		requireNotADemoSystem(id);
		ConnectedSystem system = locked(id);
		List<Change> changes = system.change(change.name(), change.requestType(), change.webhookUrl());
		SystemAdminView changed = SystemAdminView.of(system);
		if (!changes.isEmpty()) {
			// last: the trail holds its lock until this transaction commits
			events.publishEvent(new AdminChange(adminId, AuditAction.SYSTEM_CHANGED, target(system), changes,
					clock.instant()));
		}
		return changed;
	}

	/**
	 * Gives the system a new key and a new webhook secret on behalf of the admin {@code adminId}, and returns them:
	 * this is the only time they are known. The key it had is refused from the moment this commits, and a webhook that
	 * is delivered after it is signed with the new secret. The system keeps its code and its requests, and stays closed
	 * if it was: the new key is refused until it is opened. The trail records that the key was renewed, and never a
	 * key, its hash or a secret.
	 *
	 * @throws SystemRefused with the demo data on, for a system of the demo itself
	 * @throws UnknownSystem when there is no such system
	 */
	@Transactional
	RenewedKey renewKey(UUID adminId, UUID id) {
		requireNotADemoSystem(id);
		ConnectedSystem system = locked(id);
		String key = SystemKey.generate();
		String webhookSecret = WebhookSecret.generate();
		system.renewKey(SystemKey.hash(key), cipher.encrypt(webhookSecret));
		// last: the trail holds its lock until this transaction commits
		events.publishEvent(new AdminChange(adminId, AuditAction.SYSTEM_KEY_RENEWED, target(system), List.of(),
				clock.instant()));
		return new RenewedKey(key, webhookSecret);
	}

	/**
	 * Closes the system on behalf of the admin {@code adminId}, so that its key is refused from now on. A closed system
	 * keeps its code, and its pending requests and their outcomes go on. A system that is closed already stays closed:
	 * closing it again changes nothing and records nothing.
	 *
	 * @throws SystemRefused with the demo data on, for a system of the demo itself
	 * @throws UnknownSystem when there is no such system
	 */
	@Transactional
	public void close(UUID adminId, UUID id) {
		requireNotADemoSystem(id);
		ConnectedSystem system = locked(id);
		if (!system.active()) {
			return;
		}
		system.close();
		// last: the trail holds its lock until this transaction commits
		events.publishEvent(new AdminChange(adminId, AuditAction.SYSTEM_CLOSED, target(system), List.of(),
				clock.instant()));
	}

	/**
	 * Opens the system again on behalf of the admin {@code adminId}: its key is accepted again. A system that is open
	 * already stays as it is, and records nothing.
	 *
	 * @throws SystemRefused with the demo data on, for a system of the demo itself
	 * @throws UnknownSystem when there is no such system
	 */
	@Transactional
	void reopen(UUID adminId, UUID id) {
		requireNotADemoSystem(id);
		ConnectedSystem system = locked(id);
		if (system.active()) {
			return;
		}
		system.reopen();
		// last: the trail holds its lock until this transaction commits
		events.publishEvent(new AdminChange(adminId, AuditAction.SYSTEM_REOPENED, target(system), List.of(),
				clock.instant()));
	}

	/** The system, locked until the end of the transaction. Nothing may have read it before. */
	private ConnectedSystem locked(UUID id) {
		return systems.findForUpdateById(id).orElseThrow(() -> new UnknownSystem(id));
	}

	/**
	 * The systems of the demo are shared by everyone who tries it, so they stay as shipped while the demo data is on.
	 * This is looked at before the system is read and before a change is checked: whether the change would have been
	 * fine makes no difference.
	 */
	private void requireNotADemoSystem(UUID id) {
		if (demo && DemoSystems.ALL.contains(id)) {
			throw new SystemRefused(SystemRefused.Reason.DEMO_DATA, NOT_WITH_DEMO_DATA);
		}
	}

	/** The system as the admin knows it: by name, and by the id that the trail says it by. */
	private static Target target(ConnectedSystem system) {
		return new Target("system", system.id().toString(), system.name());
	}

	/** What a system begins with, after only: an address is among it for a system that has one. */
	private static List<Change> valuesOf(ConnectedSystem system) {
		List<Change> values = new ArrayList<>(List.of(new Change("name", null, system.name()),
				new Change("requestType", null, system.requestType()), new Change("code", null, system.code())));
		if (system.webhookUrl() != null) {
			values.add(new Change("webhookUrl", null, system.webhookUrl().toString()));
		}
		return values;
	}
}

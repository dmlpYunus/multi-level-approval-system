package io.github.dmlpyunus.approvalsystem.integration;

import io.github.dmlpyunus.approvalsystem.audit.AdminChange;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Change;
import io.github.dmlpyunus.approvalsystem.audit.AdminChange.Target;
import io.github.dmlpyunus.approvalsystem.audit.AuditAction;
import io.github.dmlpyunus.approvalsystem.integration.ConnectedSystems.RegisteredSystem;
import io.github.dmlpyunus.approvalsystem.secrets.SecretCipher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Collator;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * What admins do with connected systems: connect them, change them, give them a new key, close them and open them
 * again. Every change that is made goes to the audit trail, which records it in this transaction, with the values
 * before and after where there are some; a change that changes nothing records nothing. Nothing here writes a key, the
 * hash of one or a secret into the trail or into a message. These are the only ways in for an admin: the registry,
 * {@link ConnectedSystems}, registers systems and records nothing.
 * <p>
 * Whoever changes a system reads it with a lock, so admins who change the same system take turns and the trail shows
 * what each one replaced. The lock leaves the share that a request of the system takes of its row alone, see
 * {@link ConnectedSystemRepository#findForUpdateById}, so a system that files a request never waits for the admin's
 * lock on the row. Once an admin has published to the trail, a request does wait for the trail's lock until the
 * admin's transaction ends: that is why every change publishes last.
 * <p>
 * While the demo data is on, the two systems of the demo itself stay as shipped: their keys are published, everyone who
 * tries the demo shares them, and one visitor could otherwise close one or give it a key of their own for all the
 * others. The systems an admin adds are not among them.
 */
@Service
@Transactional
class SystemAdministration {

	/** What a refusal says of a demo system, as it does of the demo accounts of identity. */
	private static final String NOT_WITH_DEMO_DATA = "Not available with the demo data.";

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

	private final ConnectedSystemRepository systems;
	private final ConnectedSystems registry;
	private final SecretCipher cipher;
	private final ApplicationEventPublisher events;
	private final Clock clock;
	private final boolean demo;

	SystemAdministration(ConnectedSystemRepository systems, ConnectedSystems registry, SecretCipher cipher,
			ApplicationEventPublisher events, Clock clock, @Value("${app.demo.enabled}") boolean demo) {
		this.systems = systems;
		this.registry = registry;
		this.cipher = cipher;
		this.events = events;
		this.clock = clock;
		this.demo = demo;
	}

	/**
	 * Every system, closed or not, by name in the order of the Turkish alphabet, where Ç, Ğ, İ, Ö, Ş and Ü sit
	 * beside C, G, I, O, S and U and not after Z; by code where the names are alike.
	 */
	@Transactional(readOnly = true)
	List<SystemAdminView> all() {
		Collator turkish = Collator.getInstance(Locale.forLanguageTag("tr"));
		return systems.findAll().stream()
			.map(this::view)
			.sorted(Comparator.comparing(SystemAdminView::name, turkish).thenComparing(SystemAdminView::code))
			.toList();
	}

	/**
	 * Connects a system on behalf of the admin {@code adminId}, with a key and a webhook secret made for it, which are
	 * in the answer and nowhere else. The system goes into the audit trail with the values it begins with: the name,
	 * the request type in each language it is given in, the code and, if it has one, the webhook address.
	 *
	 * @throws SystemRefused when the code is taken, also by a closed system and also by a system that is added at the
	 * same moment
	 * @throws IllegalArgumentException when something is not valid, such as the code of the trading demo, which is
	 * reserved
	 */
	AddedSystem add(UUID adminId, NewSystem body) {
		RegisteredSystem registered = registry.register(body.name(), body.requestTypeTr(), body.requestTypeEn(),
				body.code(), body.webhookUrl());
		// The system that was just saved is in the persistence context already, so nothing is read here
		ConnectedSystem system = systems.findById(registered.id()).orElseThrow();
		AddedSystem added = new AddedSystem(view(system), registered.key(), registered.webhookSecret());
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
	SystemAdminView change(UUID adminId, UUID id, SystemChange change) {
		requireNotADemoSystem(id);
		registry.requireAllowedWebhook(change.webhookUrl());
		ConnectedSystem system = locked(id);
		List<Change> changes = system.change(change.name(), change.requestTypeTr(), change.requestTypeEn(),
				change.webhookUrl());
		SystemAdminView changed = view(system);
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
	RenewedKey renewKey(UUID adminId, UUID id) {
		requireNotADemoSystem(id);
		ConnectedSystem system = locked(id);
		String key = SystemKey.generate();
		String webhookSecret = WebhookSecret.generate();
		system.renewKey(SystemKey.hash(key), cipher.encrypt(webhookSecret));
		// Nothing reads the system between the change and the publication: a query would write the new hash first, and
		// a key is written under the strong lock on the row, taken ahead of the trail's lock, the order in which this
		// and a request being filed wait for each other. The test that holds this renewal before the trail is
		// SystemAdministrationTests.aKeyRenewalPausedBeforeTheTrailLetsASystemFileRequests.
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
	void close(UUID adminId, UUID id) {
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
		if (isDemoSystem(id)) {
			throw new SystemRefused(SystemRefused.Reason.DEMO_DATA, NOT_WITH_DEMO_DATA);
		}
	}

	/** Whether the system is one of the demo itself: an id of {@link DemoSystems}, while the demo data is on. */
	private boolean isDemoSystem(UUID id) {
		return demo && DemoSystems.ALL.contains(id);
	}

	private SystemAdminView view(ConnectedSystem system) {
		return SystemAdminView.of(system, isDemoSystem(system.id()));
	}

	/** The system as the admin knows it: by name, and by the id that the trail says it by. */
	private static Target target(ConnectedSystem system) {
		return new Target("system", system.id().toString(), system.name());
	}

	/**
	 * What a system begins with, after only: a request type in a language is among it for a system that is given one,
	 * and so is an address for a system that has one.
	 */
	private static List<Change> valuesOf(ConnectedSystem system) {
		List<Change> values = new ArrayList<>(List.of(new Change("name", null, system.name())));
		if (system.requestTypeTr() != null) {
			values.add(new Change("requestTypeTr", null, system.requestTypeTr()));
		}
		if (system.requestTypeEn() != null) {
			values.add(new Change("requestTypeEn", null, system.requestTypeEn()));
		}
		values.add(new Change("code", null, system.code()));
		if (system.webhookUrl() != null) {
			values.add(new Change("webhookUrl", null, system.webhookUrl().toString()));
		}
		return values;
	}
}

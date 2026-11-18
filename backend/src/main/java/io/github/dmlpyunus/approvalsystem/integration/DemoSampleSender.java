package io.github.dmlpyunus.approvalsystem.integration;

import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.identity.LoggedIn;
import io.github.dmlpyunus.approvalsystem.identity.Role;
import io.github.dmlpyunus.approvalsystem.identity.UserLookup;
import io.github.dmlpyunus.approvalsystem.integration.DemoSamples.Sample;
import io.github.dmlpyunus.approvalsystem.integration.DemoSamples.SystemSamples;
import io.github.dmlpyunus.approvalsystem.integration.SystemRequests.Submitted;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Sends the sample requests of {@link DemoSamples} through the path a system's own call takes,
 * {@link SystemRequests#submit}, so that the demo has an announcement and a price change waiting beside its orders.
 * Each demo system that has none pending sends one when the application is ready and when an approver or an admin logs
 * in; and one of the two sends one whenever an admin asks.
 * <p>
 * A system's next sample takes its number from how many requests the system has sent: the one it sends as its n-th is
 * {@code ornek-n}, sample n − 1 of its list, and the list starts over once it is through. So two calls at the same
 * moment send the same id with the same content, and the gate opens it once: the call that comes second finds it, as a
 * repeat or after it lost the race to open it, and neither is an error here. Nothing is locked for it, so it holds
 * across instances as well.
 * <p>
 * A system that is closed, or whose requester is closed, sends nothing. Exists only with the demo data; it sends by
 * itself only while app.demo.sample-requests.enabled is true, and for the admin either way.
 */
@Component
@ConditionalOnBooleanProperty(name = "app.demo.enabled", matchIfMissing = true)
class DemoSampleSender {

	private static final Logger log = LoggerFactory.getLogger(DemoSampleSender.class);

	/** A sample as it went: the request that stands for it, and whether this call opened it. */
	private record Sent(SystemRequestView view, boolean created) {
	}

	/** A system that can send, with its samples and how many requests it has sent. */
	private record Sendable(ConnectedSystem system, SystemSamples samples, long sent) {
	}

	private final SystemRequests requests;
	private final SystemRequestRepository sent;
	private final ConnectedSystemRepository systems;
	private final ApprovalService approvals;
	private final UserLookup users;
	private final boolean byItself;

	DemoSampleSender(SystemRequests requests, SystemRequestRepository sent, ConnectedSystemRepository systems,
			ApprovalService approvals, UserLookup users,
			@Value("${app.demo.sample-requests.enabled}") boolean byItself) {
		this.requests = requests;
		this.sent = sent;
		this.systems = systems;
		this.approvals = approvals;
		this.users = users;
		this.byItself = byItself;
	}

	/** After the demo users and systems are seeded, which run first. */
	@EventListener(ApplicationReadyEvent.class)
	@Order(Ordered.LOWEST_PRECEDENCE)
	void atStartup() {
		if (byItself) {
			topUp();
		}
	}

	/** On a thread of its own, so that the login is answered without waiting for the samples and never fails on them. */
	@Async
	@EventListener
	void on(LoggedIn login) {
		if (byItself && (login.role() == Role.APPROVER || login.role() == Role.ADMIN)) {
			topUp();
		}
	}

	/**
	 * Each demo system that can send, and has nothing pending, sends its next sample, each in a transaction of its own.
	 * Returns the requests that this call opened. A system whose sample fails, however it fails, is logged and passed
	 * over for the other: the samples are a nicety of the demo, and must never keep the application from starting.
	 */
	List<SystemRequestView> topUp() {
		List<SystemRequestView> opened = new ArrayList<>();
		for (SystemSamples samples : DemoSamples.ALL) {
			try {
				// The count is read before the pending requests are looked at: a sample that another call opens in
				// between is then either seen as pending, or not counted either, and this call sends it under the same
				// id and finds it
				sendable(samples).filter(next -> !approvals.anyPending(next.system().code()))
					.flatMap(this::send)
					.filter(Sent::created)
					.ifPresent(sample -> opened.add(sample.view()));
			}
			catch (RuntimeException failed) {
				log.error("The demo system {} sent no sample request", samples.system(), failed);
			}
		}
		return opened;
	}

	/**
	 * The demo system that has sent fewer requests sends its next sample, the announcements where the two have sent as
	 * many. One that cannot send, or whose sample is refused, is passed over for the other.
	 *
	 * @throws NoSampleToSend when neither sends one
	 */
	SystemRequestView sendNext() {
		List<Sendable> sendable = DemoSamples.ALL.stream()
			.map(this::sendable)
			.flatMap(Optional::stream)
			.sorted(Comparator.comparingLong(Sendable::sent))
			.toList();
		for (Sendable next : sendable) {
			Optional<Sent> sample = send(next);
			if (sample.isPresent()) {
				return sample.get().view();
			}
		}
		throw new NoSampleToSend();
	}

	/** The system, when it is open and the person its samples are for is too. */
	private Optional<Sendable> sendable(SystemSamples samples) {
		return systems.findById(samples.system())
			.filter(ConnectedSystem::active)
			.filter(system -> users.activeByUsername(samples.requestedBy()).isPresent())
			.map(system -> new Sendable(system, samples, sent.countBySystemId(system.id())));
	}

	/** Sends the system's next sample, and logs what it opened. Empty when the gate refused it. */
	private Optional<Sent> send(Sendable sendable) {
		ConnectedSystem system = sendable.system();
		long number = sendable.sent() + 1;
		List<Sample> list = sendable.samples().samples();
		Sample sample = list.get((int) ((number - 1) % list.size()));
		NewRequest request = new NewRequest("ornek-" + number, sample.level(), sendable.samples().requestedBy(),
				sample.title(), sample.details());
		try {
			Submitted submitted = submit(new SystemPrincipal(system.id(), system.code()), request);
			if (submitted.created()) {
				log.info("{} sent the sample request {}: {}", system.name(), request.id(), sample.title());
			}
			return Optional.of(new Sent(submitted.view(), submitted.created()));
		}
		catch (UnprocessableRequest | ConflictingRequest refused) {
			log.warn("{} sent no sample request: {}", system.name(), refused.getMessage());
			return Optional.empty();
		}
	}

	/** Submits as {@code RequestController} does, and finds the request when another call opened it first. */
	private Submitted submit(SystemPrincipal system, NewRequest request) {
		try {
			return requests.submit(system, request);
		}
		catch (DataIntegrityViolationException failed) {
			// The other call committed first, and this call's transaction was rolled back
			return new Submitted(requests.existing(system, request).orElseThrow(() -> failed), false);
		}
	}
}

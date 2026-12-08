package io.github.dmlpyunus.approvalsystem.notification;

import io.github.dmlpyunus.approvalsystem.approval.UserId;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter.SseEventBuilder;

import java.io.IOException;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** The open live streams of the web app, and who is at the other end of each. */
@Component
@EnableScheduling
class LiveUpdates {

	/** The longest a stream stays open, even with a longer-lived token. The web app then opens a new one. */
	static final Duration MAX_LIFETIME = Duration.ofMinutes(30);

	private final Set<Connection> connections = ConcurrentHashMap.newKeySet();

	/**
	 * Opens a stream for {@code user} that closes when their token expires, or after {@link #MAX_LIFETIME}. Once it is
	 * registered {@code tokenStillCounts} is asked, and a stream whose token does not is ended before anything is sent,
	 * and a check that fails registers nothing.
	 */
	SseEmitter open(UserId user, boolean admin, Duration tokenLifetime, BooleanSupplier tokenStillCounts) {
		Duration lifetime = tokenLifetime.compareTo(MAX_LIFETIME) < 0 ? tokenLifetime : MAX_LIFETIME;
		SseEmitter emitter = new SseEmitter(Math.max(lifetime.toMillis(), 1));
		Connection connection = new Connection(user, admin, emitter);
		connections.add(connection);
		emitter.onCompletion(() -> connections.remove(connection));
		emitter.onError(error -> connections.remove(connection));
		emitter.onTimeout(emitter::complete);
		// registered before this is asked: see LiveController
		boolean counts = false;
		try {
			counts = tokenStillCounts.getAsBoolean();
		}
		finally {
			if (!counts) {
				// not yet handed to the container, so the completion callback would not run: removed here, and the
				// messages other threads sent in the meantime are buffered in this emitter, which is never returned
				connections.remove(connection);
				emitter.complete();
			}
		}
		if (!counts) {
			SseEmitter ended = new SseEmitter();
			ended.complete();
			return ended;
		}
		// sends the response headers right away, so the browser knows the stream is open
		send(connection, () -> SseEmitter.event().comment("open"));
		return emitter;
	}

	void toUser(UserId user, String name, Object data) {
		send(connection -> connection.user().equals(user), name, data);
	}

	void toEveryone(String name, Object data) {
		send(connection -> true, name, data);
	}

	void toAdmins(String name, Object data) {
		send(Connection::admin, name, data);
	}

	/** Every admin but {@code except}, such as the one whose act the message is about. */
	void toAdminsExcept(UserId except, String name, Object data) {
		send(connection -> connection.admin() && !connection.user().equals(except), name, data);
	}

	void toApproversAndAdmins(Set<UserId> approvers, String name, Object data) {
		send(connection -> connection.admin() || approvers.contains(connection.user()), name, data);
	}

	/** Ends every stream of {@code user}, and no one else's. The web app opens a new one, and is refused with it. */
	void disconnect(UserId user) {
		connections.stream().filter(connection -> connection.user().equals(user))
			.forEach(connection -> connection.emitter().complete());
	}

	/** Proxies close connections that stay silent; a comment every 20 seconds keeps them open. */
	@Scheduled(fixedRate = 20, timeUnit = TimeUnit.SECONDS)
	void keepAlive() {
		connections.forEach(connection -> send(connection, () -> SseEmitter.event().comment("keep-alive")));
	}

	/** Ends every stream when the application stops, so that shutdown does not wait for them. The web app reconnects. */
	@EventListener(ContextClosedEvent.class)
	void closeAll() {
		connections.forEach(connection -> connection.emitter().complete());
	}

	private void send(Predicate<Connection> to, String name, Object data) {
		connections.stream().filter(to)
				.forEach(connection -> send(connection, () -> SseEmitter.event().name(name).data(data)));
	}

	/** An event can be written once only, so each connection gets its own. */
	private void send(Connection connection, Supplier<SseEventBuilder> event) {
		try {
			connection.emitter().send(event.get());
		}
		catch (IOException | IllegalStateException e) {
			// the browser went away; the servlet container ends the request
			connections.remove(connection);
		}
	}

	private record Connection(UserId user, boolean admin, SseEmitter emitter) {
	}
}

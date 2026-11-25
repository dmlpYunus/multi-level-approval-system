package io.github.dmlpyunus.approvalsystem.integration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Creates the demo systems of {@link DemoSystems} that are not there yet, with the keys published there. Each gets a
 * webhook secret of its own, made at random and sealed like any other. It runs first when the application is ready,
 * before the systems send their samples. Turned off with app.demo.enabled=false.
 */
@Component
@ConditionalOnBooleanProperty(name = "app.demo.enabled", matchIfMissing = true)
class DemoSystemSeeder {

	private final ConnectedSystemRepository repository;
	private final ConnectedSystems systems;

	DemoSystemSeeder(ConnectedSystemRepository repository, ConnectedSystems systems) {
		this.repository = repository;
		this.systems = systems;
	}

	@EventListener(ApplicationReadyEvent.class)
	@Order(0)
	@Transactional
	void seed() {
		create(DemoSystems.ANNOUNCEMENTS, "Duyuru sistemi", "Toplu duyuru", "Mass announcement",
				"announcement",
				DemoSystems.ANNOUNCEMENTS_KEY);
		create(DemoSystems.PRICE_CHANGES, "Online mağaza", "Fiyat değişikliği", "Price change",
				"price-change",
				DemoSystems.PRICE_CHANGES_KEY);
	}

	private void create(UUID id, String name, String requestTypeTr, String requestTypeEn, String code, String key) {
		if (!repository.existsById(id)) {
			systems.register(id, name, requestTypeTr, requestTypeEn, code, null, key);
		}
	}
}

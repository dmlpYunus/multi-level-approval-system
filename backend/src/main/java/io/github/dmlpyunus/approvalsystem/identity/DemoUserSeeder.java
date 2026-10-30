package io.github.dmlpyunus.approvalsystem.identity;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Creates the demo users of {@link DemoUsers} when they do not exist yet. Turned off with app.demo.enabled=false. */
@Component
@ConditionalOnBooleanProperty(name = "app.demo.enabled", matchIfMissing = true)
class DemoUserSeeder {

	private final AppUserRepository users;

	DemoUserSeeder(AppUserRepository users) {
		this.users = users;
	}

	@EventListener(ApplicationReadyEvent.class)
	@Transactional
	void seed() {
		create(DemoUsers.TRADER, AppUser.trader("trader", "Deniz Yılmaz", "trader@example.com", "+905550000001"));
		create(DemoUsers.APPROVER_LEVEL_5, AppUser.approver("approver5", "Elif Demir", "approver5@example.com", "+905550000015", 5));
		create(DemoUsers.APPROVER_LEVEL_4, AppUser.approver("approver4", "Mert Kaya", "approver4@example.com", "+905550000014", 4));
		create(DemoUsers.APPROVER_LEVEL_3, AppUser.approver("approver3", "Zeynep Çelik", "approver3@example.com", "+905550000013", 3));
		create(DemoUsers.APPROVER_LEVEL_2, AppUser.approver("approver2", "Can Öztürk", "approver2@example.com", "+905550000012", 2));
		create(DemoUsers.ADMIN, AppUser.admin("admin", "Admin", "admin@example.com", "+905550000099"));
	}

	private void create(UUID id, AppUser user) {
		if (!users.existsById(id)) {
			users.save(user.withId(id));
		}
	}
}

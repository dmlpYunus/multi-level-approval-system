package io.github.dmlpyunus.approvalsystem.identity;

import io.github.dmlpyunus.approvalsystem.approval.UserId;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Creates the demo users of {@link DemoUsers}, all with the password {@value DemoUsers#PASSWORD}, and gives every
 * approver and admin a one-time code that is ready, as nobody in the demo has a phone to link. It runs first when the
 * application is ready, so that the people are there for what the demo does next. Turned off with
 * app.demo.enabled=false.
 */
@Component
@ConditionalOnBooleanProperty(name = "app.demo.enabled", matchIfMissing = true)
class DemoUserSeeder {

	private final AppUserRepository users;
	private final PasswordEncoder passwords;
	private final OneTimeCodes codes;

	DemoUserSeeder(AppUserRepository users, PasswordEncoder passwords, OneTimeCodes codes) {
		this.users = users;
		this.passwords = passwords;
		this.codes = codes;
	}

	@EventListener(ApplicationReadyEvent.class)
	@Order(0)
	@Transactional
	void seed() {
		create(DemoUsers.TRADER,
				AppUser.trader("trader", "Deniz Yılmaz", "trader@example.com", "+905550000001"), "2024-03-04T09:00:00Z");
		create(DemoUsers.TRADER_2,
				AppUser.trader("trader2", "Selin Arslan", "trader2@example.com", "+905550000002"), "2025-09-15T09:00:00Z");
		create(DemoUsers.REQUESTER,
				AppUser.requester("requester", "Ayşe Şahin", "requester@example.com", "+905550000021"), "2025-02-03T09:00:00Z");
		create(DemoUsers.REQUESTER_2,
				AppUser.requester("requester2", "Burak Aksoy", "requester2@example.com", "+905550000022"), "2025-06-02T09:00:00Z");
		create(DemoUsers.APPROVER_LEVEL_5,
				AppUser.approver("approver5", "Elif Demir", "approver5@example.com", "+905550000015", 5), "2024-01-08T09:00:00Z");
		create(DemoUsers.APPROVER_LEVEL_5_B,
				AppUser.approver("approver5b", "Murat Şen", "approver5b@example.com", "+905550000016", 5), "2024-01-08T09:00:00Z");
		create(DemoUsers.APPROVER_LEVEL_5_C,
				AppUser.approver("approver5c", "Leyla Koç", "approver5c@example.com", "+905550000017", 5), "2024-01-08T09:00:00Z");
		create(DemoUsers.APPROVER_LEVEL_4,
				AppUser.approver("approver4", "Mert Kaya", "approver4@example.com", "+905550000014", 4), "2024-01-08T09:00:00Z");
		create(DemoUsers.APPROVER_LEVEL_3,
				AppUser.approver("approver3", "Zeynep Çelik", "approver3@example.com", "+905550000013", 3),
				"2024-01-08T09:00:00Z");
		create(DemoUsers.APPROVER_LEVEL_2,
				AppUser.approver("approver2", "Can Öztürk", "approver2@example.com", "+905550000012", 2), "2024-01-08T09:00:00Z");
		create(DemoUsers.ADMIN,
				AppUser.admin("admin", "Umut Aydın", "admin@example.com", "+905550000099"), "2024-01-02T09:00:00Z");

		List.of(DemoUsers.APPROVER_LEVEL_5, DemoUsers.APPROVER_LEVEL_5_B, DemoUsers.APPROVER_LEVEL_5_C,
				DemoUsers.APPROVER_LEVEL_4, DemoUsers.APPROVER_LEVEL_3, DemoUsers.APPROVER_LEVEL_2, DemoUsers.ADMIN)
				.forEach(this::linkCode);
	}

	private void create(UUID id, AppUser user, String memberSince) {
		AppUser existing = users.findById(id).orElseGet(() -> user.withId(id));
		existing.memberSince(Instant.parse(memberSince));
		if (existing.passwordHash() == null) {
			existing.changePassword(passwords.encode(DemoUsers.PASSWORD));
		}
		users.save(existing);
	}

	/** Gives the user a code unless they have one, so that a restart keeps the codes the demo has shown. */
	private void linkCode(UUID id) {
		UserId user = new UserId(id);
		if (!codes.linked(user)) {
			codes.linkNow(user);
		}
	}
}

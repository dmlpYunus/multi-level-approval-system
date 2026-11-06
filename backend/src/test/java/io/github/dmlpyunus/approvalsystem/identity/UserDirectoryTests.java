package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;

import java.util.List;
import java.util.UUID;

/** Finding a user by the name they log in with, and an open user's contact details, for other modules. */
@ApplicationModuleTest(extraIncludes = { "policy", "secrets" })
@Import(TestcontainersConfiguration.class)
class UserDirectoryTests {

	@Autowired UserLookup lookup;
	@Autowired Contacts contacts;
	@Autowired AppUserRepository users;

	@Test
	void activeByUsernameFindsActiveUsersOnly() {
		AppUser away = AppUser.requester(unique("away"), "Away", "away@example.com", "+905550000003");
		away.deactivate();
		users.save(away);

		assertThat(lookup.activeByUsername("requester")).get().extracting(UserSummary::role).isEqualTo(Role.REQUESTER);
		assertThat(lookup.activeByUsername("approver5")).get().extracting(UserSummary::role).isEqualTo(Role.APPROVER);
		assertThat(lookup.activeByUsername(away.username())).isEmpty();
		assertThat(lookup.activeByUsername(unique("nobody"))).isEmpty();
	}

	@Test
	void anActiveUserIsAContactWithTheirDetails() {
		assertThat(contacts.active(DemoUsers.APPROVER_LEVEL_4)).hasValue(new Contact(DemoUsers.APPROVER_LEVEL_4,
				"Mert Kaya", "approver4@example.com", "+905550000014"));
		assertThat(contacts.active(DemoUsers.ADMIN)).hasValue(new Contact(DemoUsers.ADMIN, "Umut Aydın",
				"admin@example.com", "+905550000099"));
	}

	@Test
	void aClosedOrUnknownUserIsNoContact() {
		AppUser away = AppUser.approver(unique("away"), "Away", "away@example.com", "+905550000003", 2);
		away.deactivate();
		users.save(away);

		assertThat(contacts.active(away.id().value())).isEmpty();
		assertThat(contacts.active(UUID.randomUUID())).isEmpty();
	}

	@Test
	void theActiveAdminsAreTheAdminsWhoAreNotClosed() {
		AppUser away = AppUser.admin(unique("away-admin"), "Away Admin", "away-admin@example.com", "+905550000004");
		away.deactivate();
		users.save(away);

		List<Contact> admins = contacts.activeAdmins();

		assertThat(admins).extracting(Contact::id).contains(DemoUsers.ADMIN).doesNotContain(away.id().value());
		// admins, and nobody else: no approver, no requester
		assertThat(admins).extracting(Contact::id).doesNotContain(DemoUsers.APPROVER_LEVEL_5, DemoUsers.REQUESTER);
		assertThat(admins).filteredOn(admin -> admin.id().equals(DemoUsers.ADMIN)).singleElement()
			.extracting(Contact::displayName).isEqualTo("Umut Aydın");
	}

	private static String unique(String prefix) {
		return prefix + "-" + UUID.randomUUID();
	}
}

package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.test.ApplicationModuleTest;

import java.util.UUID;

/** Finding a user by the name they log in with, for other modules. */
@ApplicationModuleTest(extraIncludes = { "policy", "secrets" })
@Import(TestcontainersConfiguration.class)
class UserDirectoryTests {

	@Autowired UserLookup lookup;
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

	private static String unique(String prefix) {
		return prefix + "-" + UUID.randomUUID();
	}
}

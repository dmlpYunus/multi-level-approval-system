package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** The demo users, whose ids a database holds only if the demo data has run on it. */
class DemoUsersTest {

	@Test
	void allListsEveryDemoUserOnce() throws IllegalAccessException {
		List<UUID> declared = new ArrayList<>();
		for (Field field : DemoUsers.class.getFields()) {
			if (field.getType() == UUID.class) {
				declared.add((UUID) field.get(null));
			}
		}

		// a user added to the demo and left out of the list would be missed where a database is checked for them
		assertThat(declared).hasSize(11);
		assertThat(DemoUsers.ALL).containsExactlyInAnyOrderElementsOf(declared).doesNotHaveDuplicates();
	}
}

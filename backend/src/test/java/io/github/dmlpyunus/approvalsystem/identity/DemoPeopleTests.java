package io.github.dmlpyunus.approvalsystem.identity;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.github.dmlpyunus.approvalsystem.DemoLogin;
import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.io.UnsupportedEncodingException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The people the login page lists, with the demo data on. The database is shared with the other tests, which leave
 * users of their own in it: the demo people are found among the rows, in their order, and nothing is assumed of the
 * first or last row.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DemoPeopleTests {

	static final String PEOPLE = "/api/demo/users";

	@Autowired MockMvcTester mvc;

	@Test
	void listsTheActiveDemoPeopleWithoutALogin() {
		MvcTestResult result = mvc.get().uri(PEOPLE).exchange();

		assertThat(result).hasStatusOk();
		List<String> usernames = JsonPath.read(text(result), "$[*].username");
		// by role, the approvers from the highest level down and, where the level is the same, by name
		assertThat(usernames).containsSubsequence("trader", "trader2", "requester", "requester2", "approver5",
				"approver5c", "approver5b", "approver4", "approver3", "approver2", "admin");
		List<Map<String, Object>> people = JsonPath.read(text(result), "$[*]");
		assertThat(people).allSatisfy(person -> assertThat(person.keySet())
			.containsExactlyInAnyOrder("username", "displayName", "role", "level"));
		assertThat(person(people, "approver5c")).containsEntry("displayName", "Leyla Koç")
			.containsEntry("role", "APPROVER").containsEntry("level", 5);
		assertThat(person(people, "trader")).containsEntry("displayName", "Deniz Yılmaz")
			.containsEntry("role", "TRADER").containsEntry("level", null);
		assertThat(person(people, "admin")).containsEntry("role", "ADMIN").containsEntry("level", null);
		assertThat(text(result)).doesNotContain("\"id\"", "email", "phone", "@example.com", "+90");
	}

	@Test
	void aUserTheAdminAddsShowsAtOnceAndAClosedOneDoesNot() {
		DemoLogin demo = new DemoLogin(mvc);
		String username = "listed-" + UUID.randomUUID().toString().substring(0, 8);
		MvcTestResult added = demo.withCode("admin", mvc.post().uri("/api/admin/users")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"displayName\":\"Listed " + username + "\",\"username\":\"" + username + "\",\"email\":\""
					+ username + "@example.com\",\"phoneNumber\":\"+905550000123\",\"role\":\"APPROVER\","
					+ "\"approvalLevel\":3}"));
		assertThat(added).hasStatus(HttpStatus.CREATED);
		String id = read(added, "$.user.id");
		try {
			assertThat(usernames()).contains(username);
		}
		finally {
			assertThat(demo.as("admin", mvc.post().uri("/api/admin/users/{id}/close", id))).hasStatus(HttpStatus.NO_CONTENT);
		}

		assertThat(usernames()).doesNotContain(username);
	}

	private List<String> usernames() {
		MvcTestResult result = mvc.get().uri(PEOPLE).exchange();
		assertThat(result).hasStatusOk();
		return JsonPath.read(text(result), "$[*].username");
	}

	private static Map<String, Object> person(List<Map<String, Object>> people, String username) {
		return people.stream().filter(person -> username.equals(person.get("username"))).findFirst().orElseThrow();
	}

	private static String text(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (UnsupportedEncodingException e) {
			throw new IllegalStateException(e);
		}
	}
}

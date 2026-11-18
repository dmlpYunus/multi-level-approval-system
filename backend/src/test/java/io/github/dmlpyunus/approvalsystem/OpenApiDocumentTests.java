package io.github.dmlpyunus.approvalsystem;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The API document says what the server answers: the 201 and 204 it gives, and the texts that must not be empty. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OpenApiDocumentTests {

	/** The operations the controllers answer with 201 or 204 only, read from the controllers. */
	private static final Map<String, String> ONLY = Map.ofEntries(
			Map.entry("POST /api/orders", "201"),
			Map.entry("POST /api/admin/users", "201"),
			Map.entry("POST /api/admin/systems", "201"),
			Map.entry("POST /api/admin/sample-requests", "201"),
			Map.entry("POST /api/orders/{id}/cancel", "204"),
			Map.entry("POST /api/approvals/{id}/approve", "204"),
			Map.entry("POST /api/approvals/{id}/reject", "204"),
			Map.entry("POST /api/approvals/{id}/bypass", "204"),
			Map.entry("POST /api/approvals/{id}/admin-reject", "204"),
			Map.entry("POST /api/admin/users/{id}/close", "204"),
			Map.entry("POST /api/admin/users/{id}/reopen", "204"),
			Map.entry("POST /api/admin/users/{id}/reset-code", "204"),
			Map.entry("POST /api/admin/systems/{id}/close", "204"),
			Map.entry("POST /api/admin/systems/{id}/reopen", "204"),
			Map.entry("POST /api/inbox/email/{id}/read", "204"),
			Map.entry("POST /api/inbox/sms/read", "204"),
			Map.entry("POST /api/requests/{id}/cancel", "204"));

	@Autowired MockMvcTester mvc;
	final JsonMapper json = new JsonMapper();

	@Test
	void statusesAndRequiredTextsAreDocumented() throws Exception {
		JsonNode doc = json.readTree(mvc.get().uri("/v3/api-docs").exchange().getResponse().getContentAsString());

		List<String> wrong = new ArrayList<>();
		ONLY.forEach((operation, status) -> {
			String[] parts = operation.split(" ", 2);
			JsonNode responses = doc.path("paths").path(parts[1]).path(parts[0].toLowerCase()).path("responses");
			if (!responses.has(status) || responses.has("200")) {
				wrong.add(operation + " documents " + responses.propertyNames()
						+ ", not " + status);
			}
		});
		assertThat(wrong).as("operations that do not document what they answer").isEmpty();

		// the one that answers 201 for a new request and 200 for a repeat of it documents both
		JsonNode open = doc.at("/paths/~1api~1requests/post/responses");
		assertThat(open.has("201")).isTrue();
		assertThat(open.has("200")).isTrue();

		JsonNode schemas = doc.at("/components/schemas");
		List<String> unbounded = new ArrayList<>();
		for (String field : List.of("CodeConfirmation.code", "Bypass.reason", "Bypass.code", "Reason.reason")) {
			String[] parts = field.split("\\.");
			JsonNode property = schemas.path(parts[0]).path("properties").path(parts[1]);
			if (property.path("minLength").asInt(-1) != 1) {
				unbounded.add(field + " " + property);
			}
		}
		assertThat(unbounded).as("texts that must not be empty").isEmpty();
	}
}

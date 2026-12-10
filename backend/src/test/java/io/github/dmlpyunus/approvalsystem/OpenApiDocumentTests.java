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

/**
 * The API document says what the server answers: the 201 and 204 it gives, the texts that must not be empty, and the
 * header that the changes asking for the admin's one-time code read it from.
 */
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

	/** The changes that ask for the admin's one-time code, in the X-One-Time-Code header. */
	private static final List<String> WITH_THE_ADMINS_CODE = List.of("POST /api/admin/users",
			"POST /api/admin/users/{id}/reopen", "POST /api/admin/users/{id}/reset-password",
			"POST /api/admin/users/{id}/reset-code",
			"PUT /api/admin/policies/{level}", "POST /api/admin/systems", "POST /api/admin/systems/{id}/renew-key",
			"POST /api/admin/systems/{id}/reopen");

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

	/**
	 * Each change that asks for the admin's code names its header, which is not required, so that the server can say
	 * why a call without it is refused, and has at most 32 characters, as a code in a body does. Its description says
	 * the header and the refusals of the code.
	 */
	@Test
	void theChangesThatAskForTheAdminsCodeNameTheirHeader() throws Exception {
		JsonNode doc = json.readTree(mvc.get().uri("/v3/api-docs").exchange().getResponse().getContentAsString());

		List<String> wrong = new ArrayList<>();
		for (String operation : WITH_THE_ADMINS_CODE) {
			String[] parts = operation.split(" ", 2);
			JsonNode documented = doc.path("paths").path(parts[1]).path(parts[0].toLowerCase());
			boolean named = documented.path("parameters").values().stream()
				.anyMatch(parameter -> parameter.path("name").asString("").equals("X-One-Time-Code")
						&& parameter.path("in").asString("").equals("header")
						&& !parameter.path("required").asBoolean(false)
						&& parameter.path("schema").path("maxLength").asInt(-1) == 32);
			String description = documented.path("description").asString("");
			if (!named || !description.contains("X-One-Time-Code") || !description.contains("CODE_REFUSED")
					|| !description.contains("CODE_USED") || !description.contains("CODE_LOCKED")) {
				wrong.add(operation + " " + documented.path("parameters"));
			}
		}
		assertThat(wrong).as("changes that do not say they ask for the admin's code").isEmpty();
	}

	/**
	 * Each operation, and each group of them, whose answer can be that code entry is closed says that the answer tells
	 * until when: a person who is locked out for up to a day is told when to try again.
	 */
	@Test
	void aClosedCodeEntrySaysUntilWhen() throws Exception {
		JsonNode doc = json.readTree(mvc.get().uri("/v3/api-docs").exchange().getResponse().getContentAsString());

		List<String> texts = new ArrayList<>();
		doc.path("paths").properties().forEach(path -> path.getValue().properties().forEach(operation -> texts.add(
				operation.getKey().toUpperCase() + " " + path.getKey() + ": "
						+ operation.getValue().path("description").asString(""))));
		doc.path("tags").values().forEach(tag -> texts.add(tag.path("name").asString("") + ": "
				+ tag.path("description").asString("")));

		List<String> closing = texts.stream()
			.filter(text -> text.contains("CODE_LOCKED") || text.contains("code entry is closed"))
			.toList();
		assertThat(closing).as("what says that code entry closes").hasSizeGreaterThanOrEqualTo(10);
		assertThat(closing).as("what does not say until when").allMatch(text -> text.contains("lockedUntil"));
	}
}

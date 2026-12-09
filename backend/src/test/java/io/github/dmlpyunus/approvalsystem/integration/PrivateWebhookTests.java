package io.github.dmlpyunus.approvalsystem.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.dmlpyunus.approvalsystem.DemoCodes;
import io.github.dmlpyunus.approvalsystem.DemoLogin;
import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import io.github.dmlpyunus.approvalsystem.approval.ApprovalService;
import io.github.dmlpyunus.approvalsystem.approval.RequestId;
import io.github.dmlpyunus.approvalsystem.approval.SubjectRef;
import io.github.dmlpyunus.approvalsystem.approval.UserId;
import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import io.github.dmlpyunus.approvalsystem.integration.ConnectedSystems.RegisteredSystem;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * With {@code app.webhooks.allow-private} off, which the other tests turn on to post to a server on this machine: a
 * system is not saved with a private webhook address, and a webhook that would go to one is not sent.
 */
@SpringBootTest(properties = "app.webhooks.allow-private=false")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PrivateWebhookTests {

	static final String ADMIN_SYSTEMS = "/api/admin/systems";

	@Autowired MockMvcTester mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired ConnectedSystems systems;
	@Autowired ApprovalService approvals;

	/** The address is refused before the admin's code is looked at: the code is not used up for it. */
	@Test
	void aSystemIsNotSavedWithAPrivateWebhookAddress() {
		DemoLogin demo = new DemoLogin(mvc);
		DemoCodes.forget("admin");
		try {
			String code = DemoCodes.current(demo, "admin");
			Map<String, Object> before = DemoCodes.stateOf("admin");
			for (String address : List.of("http://127.0.0.1:9000/hook", "http://localhost:8080/hook",
					"http://[::1]/hook", "http://169.254.169.254/latest/meta-data", "http://10.1.2.3:9000/approval")) {
				MvcTestResult added = demo.as("admin", mvc.post().uri(ADMIN_SYSTEMS)
					.contentType(MediaType.APPLICATION_JSON).content(body(unique("private"), address))
					.header(DemoCodes.HEADER, code));

				assertThat(added).as(address).hasStatus(HttpStatus.BAD_REQUEST);
				assertThat(added).bodyJson().extractingPath("$.detail").asString().contains("webhook address");
				// named, for the web app to say it at the field of the address in its own words
				assertThat(added).bodyJson().extractingPath("$.reason").isEqualTo("WEBHOOK_PRIVATE");
			}
			assertThat(DemoCodes.stateOf("admin")).isEqualTo(before);
		}
		finally {
			DemoCodes.forget("admin");
		}
	}

	@Test
	void aSystemIsNotChangedToAPrivateWebhookAddress() {
		DemoLogin demo = new DemoLogin(mvc);
		MvcTestResult added = demo.withCode("admin", mvc.post().uri(ADMIN_SYSTEMS)
			.contentType(MediaType.APPLICATION_JSON).content(body(unique("public"), "https://shop.example.com/hooks/approval")));
		assertThat(added).hasStatus(HttpStatus.CREATED);
		String systemId = com.jayway.jsonpath.JsonPath.read(content(added), "$.system.id");

		MvcTestResult changed = demo.as("admin", mvc.put().uri(ADMIN_SYSTEMS + "/{id}", systemId)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"Sistem\",\"requestTypeTr\":\"Talep\",\"webhookUrl\":\"http://127.0.0.1:9000/hook\"}"));

		assertThat(changed).hasStatus(HttpStatus.BAD_REQUEST);
		assertThat(changed).bodyJson().extractingPath("$.detail").asString().contains("webhook address");
		assertThat(changed).bodyJson().extractingPath("$.reason").isEqualTo("WEBHOOK_PRIVATE");
	}

	/** A system that is not there is looked for before its new address is checked: not found, whatever the address. */
	@Test
	void anUnknownSystemIsNotFoundWhateverItsNewAddress() {
		DemoLogin demo = new DemoLogin(mvc);
		String nobody = UUID.randomUUID().toString();

		MvcTestResult changed = demo.as("admin", mvc.put().uri(ADMIN_SYSTEMS + "/{id}", nobody)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"Sistem\",\"requestTypeTr\":\"Talep\",\"webhookUrl\":\"http://127.0.0.1:9000/hook\"}"));

		assertThat(changed).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(changed).bodyJson().extractingPath("$.detail").isEqualTo("No system with id " + nobody);
	}

	@Test
	void aWebhookToAPrivateAddressIsNotSent() throws IOException {
		try (WebhookReceiver receiver = WebhookReceiver.answering(204)) {
			RegisteredSystem system = systems.register("Webhook testi", "Test talebi", null, unique("hook"),
					java.net.URI.create("https://shop.example.com/hooks/approval"));
			// an address saved before the rule, or a name that now resolves inside the network
			jdbc.update("UPDATE connected_system SET webhook_url = ? WHERE code = ?", receiver.url().toString(),
					system.code());
			RequestId request = approvals.submit(SubjectRef.of(system.code(), "w-" + UUID.randomUUID()), 1,
					new UserId(DemoUsers.REQUESTER), "Test talebi");

			approvals.approve(request, new UserId(DemoUsers.APPROVER_LEVEL_2));

			// recorded as any failed webhook is: the event is left incomplete, to be handed over again
			await().atMost(Duration.ofSeconds(30)).until(() -> failedPublications(request) == 1);
			assertThat(receiver.calls()).isEmpty();
		}
	}

	private int failedPublications(RequestId request) {
		return jdbc.queryForObject("SELECT count(*) FROM event_publication WHERE listener_id LIKE '%Webhooks.on%' "
				+ "AND serialized_event LIKE ? AND status = 'FAILED'", Integer.class, "%" + request.value() + "%");
	}

	private static String body(String code, String webhookUrl) {
		return "{\"name\":\"Sistem\",\"requestTypeTr\":\"Talep\",\"code\":\"" + code + "\",\"webhookUrl\":\""
				+ webhookUrl + "\"}";
	}

	private static String content(MvcTestResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (java.io.UnsupportedEncodingException e) {
			throw new IllegalStateException(e);
		}
	}

	private static String unique(String prefix) {
		return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
	}
}

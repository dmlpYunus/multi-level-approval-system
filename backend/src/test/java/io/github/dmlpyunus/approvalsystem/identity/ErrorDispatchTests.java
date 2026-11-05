package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * What a caller is told when something fails that nobody expected: 500, whatever token they hold, or none. The
 * container answers such a failure with a dispatch of its own to the error page, which the security rules have to let
 * through; rules that did not would turn the 500 into a 403 for a person with a setup token and into a 401 for
 * someone calling a public endpoint. That dispatch does not happen in MockMvc, so this goes over real HTTP.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, ErrorDispatchTests.Fixtures.class })
class ErrorDispatchTests {

	/** Where Tomcat logs a request that failed with an exception nothing handled. */
	static final String CONTAINER_LOGGER = "org.apache.catalina.core.ContainerBase.[Tomcat].[localhost].[/].[dispatcherServlet]";

	@LocalServerPort int port;
	@Autowired JdbcTemplate jdbc;
	@Autowired JwtEncoder jwt;

	final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
	final List<UUID> people = new ArrayList<>();

	@BeforeEach
	void leaveTheExpectedFailuresOutOfTheLog() {
		// the container logs a failure that nobody expected with its whole stack, and these tests make three
		LoggingSystem.get(getClass().getClassLoader()).setLogLevel(CONTAINER_LOGGER, LogLevel.OFF);
	}

	@AfterEach
	void removeThePeople() {
		LoggingSystem.get(getClass().getClassLoader()).setLogLevel(CONTAINER_LOGGER, null);
		for (UUID person : people) {
			jdbc.update("DELETE FROM user_code WHERE user_id = ?", person);
			jdbc.update("DELETE FROM app_user WHERE id = ?", person);
		}
	}

	@Test
	void aStepOfTheFirstLoginThatFailsUnexpectedlyAnswers500ToAnyToken() throws Exception {
		// a stored code secret that cannot be opened, as when ENCRYPTION_KEY has changed
		UUID person = person();
		jdbc.update("INSERT INTO user_code (user_id, secret) VALUES (?, ?)", person, "not a sealed secret");

		HttpResponse<String> withSetupToken = post("/api/auth/code/confirm", token(person, "setup", "PASSWORD"),
				"{\"code\":\"123456\"}");
		HttpResponse<String> withRoles = post("/api/auth/code/confirm", token(person, "roles", List.of("REQUESTER")),
				"{\"code\":\"123456\"}");

		assertThat(withSetupToken.statusCode()).isEqualTo(500);
		assertThat(withRoles.statusCode()).isEqualTo(500);
		// and it tells nothing of what failed
		assertThat(withSetupToken.body()).doesNotContain("sealed", "secret");
	}

	@Test
	void aPublicEndpointThatFailsUnexpectedlyAnswers500() throws Exception {
		HttpResponse<String> failed = get("/swagger-ui/unexpected-failure", null);

		assertThat(failed.statusCode()).isEqualTo(500);
		assertThat(failed.body()).doesNotContain("nobody expected");
	}

	@Test
	void theErrorPageIsNotOpenToACaller() throws Exception {
		// only the container's dispatch is let through, not a call to the same address
		assertThat(get("/error", null).statusCode()).isEqualTo(401);
		UUID person = person();
		assertThat(get("/error", token(person, "setup", "PASSWORD")).statusCode()).isEqualTo(403);
	}

	/** A requester who can log in; the database is shared, so they are removed after the test. */
	private UUID person() {
		UUID id = UUID.randomUUID();
		people.add(id);
		jdbc.update("""
				INSERT INTO app_user (id, username, display_name, email, phone_number, role, active, password_hash)
				VALUES (?, ?, 'Unexpected', 'unexpected@example.com', '+905550000077', 'REQUESTER', TRUE, '{noop}unused')""",
				id, "unexpected-" + id.toString().substring(0, 8));
		return id;
	}

	private String usernameOf(UUID person) {
		return jdbc.queryForObject("SELECT username FROM app_user WHERE id = ?", String.class, person);
	}

	/** A token for the person, signed with the application's key, that carries one claim: the roles or the setup step. */
	private String token(UUID person, String claim, Object value) {
		Instant now = Instant.now();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer("multi-level-approval-system")
			.subject(person.toString())
			.issuedAt(now)
			.expiresAt(now.plusSeconds(600))
			.claim("username", usernameOf(person))
			.claim(claim, value)
			.build();
		return jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
	}

	private HttpResponse<String> get(String path, String token) throws IOException, InterruptedException {
		return send(request(path, token).GET().build());
	}

	private HttpResponse<String> post(String path, String token, String body) throws IOException, InterruptedException {
		return send(request(path, token).header("Content-Type", "application/json")
			.POST(BodyPublishers.ofString(body))
			.build());
	}

	private HttpRequest.Builder request(String path, String token) {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
		return token == null ? request : request.header("Authorization", "Bearer " + token);
	}

	private HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
		return http.send(request, BodyHandlers.ofString());
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class Fixtures {

		@Bean
		UnexpectedFailure unexpectedFailure() {
			return new UnexpectedFailure();
		}
	}

	/** An endpoint on a path that is open to everyone, which fails the way nobody expects. */
	@RestController
	static class UnexpectedFailure {

		@GetMapping("/swagger-ui/unexpected-failure")
		String fail() {
			throw new IllegalStateException("Something nobody expected");
		}
	}
}

package io.github.dmlpyunus.approvalsystem;

import static io.github.dmlpyunus.approvalsystem.DemoLogin.read;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.dmlpyunus.approvalsystem.identity.DemoUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.time.Instant;
import java.util.List;

/** Who may do what. See the Security section of the README. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class SecurityTests {

	static final String ORDER = "{\"symbol\":\"GARAN\",\"side\":\"BUY\",\"quantity\":1000,\"price\":60.00}";

	@Autowired MockMvcTester mvc;
	@Autowired JwtEncoder jwt;
	@Autowired JdbcTemplate jdbc;
	DemoLogin demo;

	@BeforeEach
	void setUp() {
		demo = new DemoLogin(mvc);
	}

	@Test
	void requestsWithoutATokenAreUnauthorized() {
		assertThat(mvc.get().uri("/api/orders")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void forgedTokensAreUnauthorized() {
		assertThat(mvc.get().uri("/api/orders").header(HttpHeaders.AUTHORIZATION, "Bearer not.a.token"))
			.hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void wrongPasswordsAreUnauthorized() {
		assertThat(demo.login("trader", "wrong")).hasStatus(HttpStatus.UNAUTHORIZED);
		assertThat(demo.login("nobody", "demo")).hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void passwordsAreStoredAsBcryptHashes() {
		assertThat(jdbc.queryForObject("SELECT password_hash FROM app_user WHERE username = 'trader'", String.class))
			.startsWith("{bcrypt}$2");
	}

	@Test
	void expiredTokensAreUnauthorized() {
		Instant now = Instant.now();

		assertThat(mvc.get().uri("/api/orders").header(HttpHeaders.AUTHORIZATION, "Bearer " + traderToken(now.plusSeconds(600))))
			.hasStatusOk();
		assertThat(mvc.get().uri("/api/orders").header(HttpHeaders.AUTHORIZATION, "Bearer " + traderToken(now.minusSeconds(600))))
			.hasStatus(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void loginReturnsATokenAndWhoTheUserIs() {
		var result = demo.login("approver3", "demo");

		assertThat(result).hasStatusOk();
		assertThat(result).bodyJson().extractingPath("$.user.role").isEqualTo("APPROVER");
		assertThat(result).bodyJson().extractingPath("$.user.approvalLevel").isEqualTo(3);
		assertThat(result).bodyJson().extractingPath("$.user.displayName").isEqualTo("Zeynep Çelik");

		assertThat(mvc.get().uri("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + read(result, "$.accessToken")))
			.hasStatusOk()
			.bodyJson().extractingPath("$.username").isEqualTo("approver3");
	}

	@Test
	void tradersCannotDecide() {
		String requestId = demo.approvalRequestOfNewOrder(ORDER);

		assertThat(demo.as("trader", mvc.post().uri("/api/approvals/{id}/approve", requestId)))
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void tradersCannotSeeTheApprovalQueue() {
		assertThat(demo.as("trader", mvc.get().uri("/api/approvals/pending"))).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(demo.as("trader", mvc.get().uri("/api/approvals?status=PENDING_APPROVAL"))).hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void approversCannotPlaceOrders() {
		assertThat(demo.as("approver5", mvc.post().uri("/api/orders").contentType(MediaType.APPLICATION_JSON).content(ORDER)))
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void requestersNeitherDecideNorPlaceOrders() {
		assertThat(demo.as("requester", mvc.get().uri("/api/approvals/pending"))).hasStatus(HttpStatus.FORBIDDEN);
		assertThat(demo.as("requester", mvc.post().uri("/api/orders").contentType(MediaType.APPLICATION_JSON).content(ORDER)))
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void onlyAdminsCanBypass() {
		String requestId = demo.approvalRequestOfNewOrder(ORDER);

		assertThat(demo.as("approver5", mvc.post().uri("/api/approvals/{id}/bypass", requestId)
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"I am in a hurry\"}")))
			.hasStatus(HttpStatus.FORBIDDEN);
	}

	@Test
	void onlyAdminsReadTheAuditTrail() {
		for (String user : new String[] { "trader", "approver5" }) {
			assertThat(demo.as(user, mvc.get().uri("/api/audit"))).hasStatus(HttpStatus.FORBIDDEN);
			assertThat(demo.as(user, mvc.get().uri("/api/audit/check"))).hasStatus(HttpStatus.FORBIDDEN);
		}
		assertThat(demo.as("admin", mvc.get().uri("/api/audit"))).hasStatusOk();
		assertThat(demo.as("admin", mvc.get().uri("/api/audit/check")))
			.hasStatusOk()
			.bodyJson().extractingPath("$.intact").isEqualTo(true);
	}

	@Test
	void tradersSeeOnlyTheirOwnOrders() {
		String orderId = read(demo.as("trader", mvc.post().uri("/api/orders")
				.contentType(MediaType.APPLICATION_JSON).content(ORDER)), "$.id");

		assertThat(demo.as("trader2", mvc.get().uri("/api/orders/{id}", orderId))).hasStatus(HttpStatus.NOT_FOUND);
		assertThat(demo.as("approver3", mvc.get().uri("/api/orders/{id}", orderId))).hasStatusOk();
	}

	@Test
	void apiDocsArePublicAndDescribeBearerTokens() {
		assertThat(mvc.get().uri("/v3/api-docs"))
			.hasStatusOk()
			.bodyText().contains("/api/orders", "/api/auth/login", "bearer");
	}

	/** A token for the demo trader, signed with the application's key, that expires at {@code expiresAt}. */
	private String traderToken(Instant expiresAt) {
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.subject(DemoUsers.TRADER.toString())
			.issuedAt(expiresAt.minusSeconds(3600))
			.expiresAt(expiresAt)
			.claim("roles", List.of("TRADER"))
			.build();
		return jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
	}
}

package io.github.dmlpyunus.approvalsystem;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MockMvcTester.MockMvcRequestBuilder;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.io.UnsupportedEncodingException;

/** Logs in as a demo user and sends requests with their token. Public, for the tests of other packages. */
public record DemoLogin(MockMvcTester mvc) {

	static final String DEMO_PASSWORD = "demo";

	MvcTestResult login(String username, String password) {
		return mvc.post().uri("/api/auth/login")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}")
			.exchange();
	}

	String token(String username) {
		MvcTestResult result = login(username, DEMO_PASSWORD);
		assertThat(result).hasStatusOk();
		return read(result, "$.accessToken");
	}

	public MvcTestResult as(String username, MockMvcRequestBuilder request) {
		return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token(username)).exchange();
	}

	/** Sends the request as the demo user, with the code the demo shows them in {@link DemoCodes#HEADER}. */
	public MvcTestResult withCode(String username, MockMvcRequestBuilder request) {
		return as(username, request.header(DemoCodes.HEADER, DemoCodes.current(this, username)));
	}

	/** Places an order as the demo trader. Only staff see its approval request, so an admin looks it up. */
	String approvalRequestOfNewOrder(String order) {
		String orderId = read(
				as("trader", mvc.post().uri("/api/orders").contentType(MediaType.APPLICATION_JSON).content(order)), "$.id");
		return read(as("admin", mvc.get().uri("/api/orders/{id}", orderId)), "$.approvalRequestId");
	}

	public static String read(MvcTestResult result, String path) {
		try {
			return JsonPath.read(result.getResponse().getContentAsString(), path).toString();
		}
		catch (UnsupportedEncodingException e) {
			throw new IllegalStateException(e);
		}
	}
}

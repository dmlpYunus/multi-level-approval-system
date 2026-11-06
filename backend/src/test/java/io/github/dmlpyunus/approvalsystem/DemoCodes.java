package io.github.dmlpyunus.approvalsystem;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.io.UnsupportedEncodingException;
import java.util.Map;

/**
 * The one-time code a demo person gives with a decision, read the way the web app reads it. Public, for the tests of
 * other packages. The codes of the demo people belong to every test, so what a test used is forgotten here when it
 * leaves the person without a code.
 */
public final class DemoCodes {

	/** The database of the whole test run, so that no test context is needed to reach it. */
	private static final JdbcTemplate JDBC = new JdbcTemplate(new DriverManagerDataSource(
			TestcontainersConfiguration.POSTGRES.getJdbcUrl(), TestcontainersConfiguration.POSTGRES.getUsername(),
			TestcontainersConfiguration.POSTGRES.getPassword()));

	private DemoCodes() {
	}

	/**
	 * The code the demo shows {@code username} beside the field, which the server accepts. A person who used the codes
	 * of this step and of the next one is shown none until the step turns: what they used is forgotten, and the code
	 * asked for again.
	 */
	public static String current(DemoLogin demo, String username) {
		String code = shown(demo, username);
		if (code == null) {
			forget(username);
			code = shown(demo, username);
		}
		assertThat(code).as("the demo code of %s", username).isNotNull();
		return code;
	}

	/** Makes the code of {@code username} one that no one has used and no wrong code was tried on, and opens it. */
	public static void forget(String username) {
		JDBC.update("UPDATE user_code SET last_step = NULL, failures = 0, locked_until = NULL "
				+ "WHERE user_id = (SELECT id FROM app_user WHERE username = ?)", username);
	}

	/**
	 * What the server remembers of the codes of {@code username}: the last step used ({@code last_step}), the wrong codes
	 * in a row ({@code failures}) and until when code entry is closed ({@code locked_until}).
	 */
	public static Map<String, Object> stateOf(String username) {
		return JDBC.queryForMap("SELECT last_step, failures, locked_until FROM user_code "
				+ "WHERE user_id = (SELECT id FROM app_user WHERE username = ?)", username);
	}

	/** The code in the answer of the demo endpoint, or null while the server accepts none. */
	private static String shown(DemoLogin demo, String username) {
		MvcTestResult answer = demo.as(username, demo.mvc().get().uri("/api/auth/code/demo"));
		assertThat(answer).hasStatus(HttpStatus.OK);
		try {
			return JsonPath.read(answer.getResponse().getContentAsString(), "$.code");
		}
		catch (UnsupportedEncodingException e) {
			throw new IllegalStateException(e);
		}
	}
}

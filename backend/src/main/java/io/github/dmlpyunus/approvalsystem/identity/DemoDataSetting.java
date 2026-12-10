package io.github.dmlpyunus.approvalsystem.identity;

import java.util.Locale;
import java.util.Map;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Lets the demo data setting (app.demo.enabled, set by DEMO_DATA) be exactly true or false, and stops the backend for
 * anything else. The setting is read in two ways: the conditions on the demo beans, the first admin and the real
 * database guard match only the words true and false, while the places that take it as a boolean also accept 0, 1,
 * yes, no, on and off. A value such as DEMO_DATA=0 would then turn the first admin and the guard off while the rest of
 * the application reads it as false.
 * <p>
 * It runs after the configuration files are read, so the value it checks is the one every reader would see. A value of
 * true or false in any case, with spaces around it, is put back as plain lower-case true or false in a property source
 * that comes first, so that both ways of reading agree. A missing value is left to the default of application.yml.
 */
public class DemoDataSetting implements EnvironmentPostProcessor, Ordered {

	/** The name of the setting. */
	static final String PROPERTY = "app.demo.enabled";

	private static final String SOURCE = "demoDataSetting";

	/**
	 * @throws IllegalStateException when the setting is anything but true or false
	 */
	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		String value = environment.getProperty(PROPERTY);
		if (value == null) {
			return;
		}
		String word = value.trim().toLowerCase(Locale.ROOT);
		if (!word.equals("true") && !word.equals("false")) {
			throw new IllegalStateException("DEMO_DATA must be true or false, not \"" + value + "\"");
		}
		environment.getPropertySources().addFirst(new MapPropertySource(SOURCE, Map.of(PROPERTY, word)));
	}

	@Override
	public int getOrder() {
		return Ordered.LOWEST_PRECEDENCE;
	}
}

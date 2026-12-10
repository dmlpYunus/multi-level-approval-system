package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.mock.env.MockPropertySource;

/** What the demo data setting accepts, before any bean reads it. */
class DemoDataSettingTest {

	private final DemoDataSetting setting = new DemoDataSetting();

	private StandardEnvironment environmentWith(String value) {
		StandardEnvironment environment = new StandardEnvironment();
		environment.getPropertySources()
			.addFirst(new MockPropertySource().withProperty(DemoDataSetting.PROPERTY, value));
		return environment;
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "1", "yes", "no", "on", "off", "", "tru" })
	void refusesValuesOtherThanTrueOrFalse(String value) {
		assertThatThrownBy(() -> setting.postProcessEnvironment(environmentWith(value), new SpringApplication()))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("DEMO_DATA")
			.hasMessageContaining("\"" + value + "\"");
	}

	@ParameterizedTest
	@ValueSource(strings = { "true", "FALSE", " True " })
	void acceptsTrueAndFalseInAnyCase(String value) {
		StandardEnvironment environment = environmentWith(value);

		setting.postProcessEnvironment(environment, new SpringApplication());

		String normalized = value.trim().toLowerCase();
		assertThat(environment.getProperty(DemoDataSetting.PROPERTY)).isEqualTo(normalized);
		assertThat(environment.getProperty(DemoDataSetting.PROPERTY, Boolean.class))
			.isEqualTo(Boolean.valueOf(normalized));
	}

	@Test
	void aMissingValueIsLeftAlone() {
		StandardEnvironment environment = new StandardEnvironment();

		setting.postProcessEnvironment(environment, new SpringApplication());

		assertThat(environment.getProperty(DemoDataSetting.PROPERTY)).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = { "FALSE", " True " })
	void theConditionsAndTheValueReadersAgreeAfterStartup(String value) {
		SpringApplication application = new SpringApplication(Probe.class);
		application.setWebApplicationType(WebApplicationType.NONE);
		String argument = "--" + DemoDataSetting.PROPERTY + "=" + value;
		try (ConfigurableApplicationContext context = application.run(argument)) {
			boolean on = value.trim().equalsIgnoreCase("true");
			assertThat(context.getBeansOfType(WhenOn.class)).hasSize(on ? 1 : 0);
			assertThat(context.getBean(Reader.class).demo()).isEqualTo(on);
		}
	}

	@Test
	void startupFailsForAValueThatIsNotTrueOrFalse() {
		SpringApplication application = new SpringApplication(Probe.class);
		application.setWebApplicationType(WebApplicationType.NONE);

		assertThatThrownBy(() -> application.run("--" + DemoDataSetting.PROPERTY + "=0"))
			.hasStackTraceContaining("DEMO_DATA must be true or false, not \"0\"");
	}

	record WhenOn() {
	}

	record Reader(boolean demo) {
	}

	@Configuration(proxyBeanMethods = false)
	static class Probe {

		@Bean
		@ConditionalOnBooleanProperty(name = DemoDataSetting.PROPERTY, matchIfMissing = true)
		WhenOn whenOn() {
			return new WhenOn();
		}

		@Bean
		Reader reader(@Value("${app.demo.enabled}") boolean demo) {
			return new Reader(demo);
		}
	}
}

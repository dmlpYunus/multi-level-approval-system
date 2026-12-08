package io.github.dmlpyunus.approvalsystem.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Clock;

/** The endpoint of the demo codes is there only with the demo data, as the demo seeders are. */
class CodeControllerTest {

	/** Only whether the controller becomes a bean is looked at, so the codes it is given are never asked. */
	final ApplicationContextRunner context = new ApplicationContextRunner()
		.withBean(Clock.class, Clock::systemUTC)
		.withBean(OneTimeCodes.class, () -> new OneTimeCodes(null, null, null, null, Clock.systemUTC(), true))
		.withUserConfiguration(CodeController.class);

	@Test
	void isMappedWithTheDemoData() {
		context.withPropertyValues("app.demo.enabled=true")
			.run(started -> assertThat(started).hasSingleBean(CodeController.class));
	}

	@Test
	void isMappedWhenTheSettingIsMissing() {
		context.run(started -> assertThat(started).hasSingleBean(CodeController.class));
	}

	@Test
	void isNotMappedWithoutTheDemoData() {
		context.withPropertyValues("app.demo.enabled=false")
			.run(started -> assertThat(started).doesNotHaveBean(CodeController.class));
	}
}

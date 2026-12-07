package io.github.dmlpyunus.approvalsystem.notification;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The installation's notification settings: the defaults of {@code application.yml}, what the four environment
 * variables set, and that a wrong value stops the start with a message that names the variable.
 */
class NotificationSettingsTest {

	/** Loads {@code application.yml}, where the variables are read, and registers the settings as the app does. */
	final ApplicationContextRunner context = new ApplicationContextRunner()
		.withInitializer(new ConfigDataApplicationContextInitializer())
		.withUserConfiguration(NotificationConfiguration.class);

	@Test
	void theDefaultsLoad() {
		context.run(started -> {
			assertThat(started).hasNotFailed();
			NotificationSettings settings = started.getBean(NotificationSettings.class);

			assertThat(settings.appUrl()).isEqualTo("http://localhost:4200");
			assertThat(settings.language()).isEqualTo("en");
			assertThat(settings.timeZone()).isEqualTo("UTC");
			assertThat(settings.locale()).isEqualTo(Locale.ENGLISH);
			assertThat(settings.zone()).isEqualTo(ZoneId.of("UTC"));
		});
	}

	@Test
	void theVariablesSetTheSettings() {
		context.withPropertyValues("APP_URL=https://approvals.example.com", "NOTIFICATION_LANGUAGE=tr",
				"NOTIFICATION_TIME_ZONE=Europe/Istanbul").run(started -> {
					assertThat(started).hasNotFailed();
					NotificationSettings settings = started.getBean(NotificationSettings.class);

					assertThat(settings.appUrl()).isEqualTo("https://approvals.example.com");
					assertThat(settings.locale()).isEqualTo(Locale.forLanguageTag("tr"));
					assertThat(settings.zone()).isEqualTo(ZoneId.of("Europe/Istanbul"));
				});
	}

	@Test
	void aTrailingSlashOfTheAppUrlIsDropped() {
		for (String given : List.of("https://approvals.example.com/", "https://approvals.example.com///")) {
			context.withPropertyValues("APP_URL=" + given).run(started -> {
				assertThat(started).as(given).hasNotFailed();
				assertThat(started.getBean(NotificationSettings.class).appUrl()).isEqualTo("https://approvals.example.com");
			});
		}
		context.withPropertyValues("APP_URL=http://localhost:8080/gate/").run(started -> assertThat(
				started.getBean(NotificationSettings.class).appUrl()).isEqualTo("http://localhost:8080/gate"));
	}

	@Test
	void aHostNameThatDockerWouldGiveAServiceIsAnAddress() {
		context.withPropertyValues("APP_URL=http://approval_web:8080").run(started -> assertThat(
				started.getBean(NotificationSettings.class).appUrl()).isEqualTo("http://approval_web:8080"));
	}

	@Test
	void aLanguageThatIsNotEnglishOrTurkishStopsTheStart() {
		context.withPropertyValues("NOTIFICATION_LANGUAGE=de").run(started -> {
			assertThat(startFailure(started)).contains("NOTIFICATION_LANGUAGE").doesNotContain("APP_URL",
					"NOTIFICATION_TIME_ZONE");
		});
	}

	@Test
	void aTimeZoneThatDoesNotExistStopsTheStart() {
		for (String zone : List.of("Mars/Base", "", "UTC+25", "not a zone")) {
			context.withPropertyValues("NOTIFICATION_TIME_ZONE=" + zone).run(started -> {
				assertThat(startFailure(started)).as(zone).contains("NOTIFICATION_TIME_ZONE")
					.doesNotContain("APP_URL", "NOTIFICATION_LANGUAGE");
			});
		}
	}

	@Test
	void anAddressThatIsNotAnAbsoluteHttpOrHttpsUrlStopsTheStart() {
		for (String url : List.of("ftp://x", "localhost:4200", "/approvals", "http://", "https:///path", "not a url", "",
				"https://x.example/?a=1", "https://x.example/#top", "mailto:me@example.com")) {
			context.withPropertyValues("APP_URL=" + url).run(started -> {
				assertThat(startFailure(started)).as(url).contains("APP_URL").doesNotContain("NOTIFICATION_LANGUAGE",
						"NOTIFICATION_TIME_ZONE");
			});
		}
	}

	@Test
	void anAddressWithAUserNameOrAPasswordStopsTheStart() {
		// a link in a mail must not carry credentials, also where the host is a name that java.net.URI takes as a registry
		for (String url : List.of("http://user@x.example", "https://user:secret@x.example", "http://@x.example",
				"http://user:secret@approval_web:8080")) {
			context.withPropertyValues("APP_URL=" + url).run(started -> {
				assertThat(startFailure(started)).as(url).contains("APP_URL")
					.doesNotContain("NOTIFICATION_LANGUAGE", "NOTIFICATION_TIME_ZONE", "secret");
			});
		}
	}

	@Test
	void anAddressWithNoHostStopsTheStart() {
		for (String url : List.of("http://:80", "https://:8443/gate", "http://:", "http://x:abc")) {
			context.withPropertyValues("APP_URL=" + url).run(started -> {
				assertThat(startFailure(started)).as(url).contains("APP_URL").doesNotContain("NOTIFICATION_LANGUAGE",
						"NOTIFICATION_TIME_ZONE");
			});
		}
	}

	@Test
	void theRetentionIsNinetyDaysUnlessSet() {
		context.run(started -> assertThat(started.getBean(NotificationSettings.class).retentionPeriod())
			.isEqualTo(Duration.ofDays(90)));
		context.withPropertyValues("NOTIFICATION_RETENTION=720h").run(started -> assertThat(
				started.getBean(NotificationSettings.class).retentionPeriod()).isEqualTo(Duration.ofDays(30)));
	}

	@Test
	void aRetentionThatIsNotAPositiveDurationStopsTheStart() {
		for (String retention : List.of("0", "0d", "-1d", "", "soon", "90 days")) {
			context.withPropertyValues("NOTIFICATION_RETENTION=" + retention).run(started -> {
				assertThat(startFailure(started)).as(retention).contains("NOTIFICATION_RETENTION")
					.doesNotContain("APP_URL", "NOTIFICATION_LANGUAGE", "NOTIFICATION_TIME_ZONE");
			});
		}
	}

	@Test
	void everyWrongValueIsNamed() {
		context.withPropertyValues("APP_URL=ftp://x", "NOTIFICATION_LANGUAGE=de", "NOTIFICATION_TIME_ZONE=Mars/Base",
				"NOTIFICATION_RETENTION=0").run(started -> assertThat(startFailure(started)).contains("APP_URL",
					"NOTIFICATION_LANGUAGE", "NOTIFICATION_TIME_ZONE", "NOTIFICATION_RETENTION"));
	}

	/** What the start failed with, the messages of the exception and of everything it was caused by. */
	private static String startFailure(AssertableApplicationContext started) {
		assertThat(started).hasFailed();
		List<String> messages = new ArrayList<>();
		for (Throwable failure = started.getStartupFailure(); failure != null; failure = failure.getCause()) {
			messages.add(failure.getMessage());
		}
		return String.join("\n", messages);
	}
}

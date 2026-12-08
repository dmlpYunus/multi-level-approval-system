package io.github.dmlpyunus.approvalsystem.notification;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.mail.Message.RecipientType;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.mail.autoconfigure.MailHealthContributorAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The SMTP sender of the installation, from {@code MAIL_HOST}, {@code MAIL_PORT}, {@code MAIL_USERNAME},
 * {@code MAIL_PASSWORD} and {@code MAIL_FROM}. It is the notification's own: Spring Boot's mail settings are never set,
 * so Boot makes none of its own.
 */
class EmailConfigurationTest {

	static final String HOST = "smtp.example.com";

	static final String FROM = "Onay Sistemi <onay@example.com>";

	final ApplicationContextRunner context = new ApplicationContextRunner()
		.withUserConfiguration(EmailConfiguration.class);

	@Test
	void withoutAHostThereIsNoMailSender() {
		context.run(started -> assertThat(started).hasNotFailed()
			.doesNotHaveBean(JavaMailSender.class)
			.doesNotHaveBean(EmailSender.class));
		// as the compose file passes an unset variable on
		context.withPropertyValues("app.notifications.mail.host=", "app.notifications.mail.from=" + FROM)
			.run(started -> assertThat(started).hasNotFailed()
				.doesNotHaveBean(JavaMailSender.class)
				.doesNotHaveBean(EmailSender.class));
	}

	@Test
	void aHostWithoutAnAddressToSendFromStopsTheStart() {
		for (String from : List.of("", "not an address", "a@example.com, b@example.com")) {
			context.withPropertyValues("app.notifications.mail.host=" + HOST, "app.notifications.mail.from=" + from)
				.run(started -> {
					assertThat(started).as("MAIL_FROM '%s'", from).hasFailed();
					assertThat(started.getStartupFailure()).as("MAIL_FROM '%s'", from)
						.rootCause()
						.hasMessageContaining("MAIL_FROM");
				});
		}
		context.withPropertyValues("app.notifications.mail.host=" + HOST).run(started -> {
			assertThat(started).hasFailed();
			assertThat(started.getStartupFailure()).rootCause().hasMessageContaining("MAIL_FROM");
		});
	}

	@Test
	void port465SpeaksTlsFromTheStart() {
		withHost("app.notifications.mail.port=465").run(started -> {
			JavaMailSenderImpl sender = started.getBean(JavaMailSenderImpl.class);

			assertThat(sender.getHost()).isEqualTo(HOST);
			assertThat(sender.getPort()).isEqualTo(465);
			assertThat(sender.getProtocol()).isEqualTo("smtp");
			assertThat(sender.getJavaMailProperties()).containsEntry("mail.smtp.ssl.enable", "true")
				.doesNotContainKey("mail.smtp.starttls.enable");
		});
	}

	@Test
	void anyOtherPortUpgradesWithStartTlsAnd587IsTheDefault() {
		for (String port : List.of("", "587", "25", "2525")) {
			withHost("app.notifications.mail.port=" + port).run(started -> {
				JavaMailSenderImpl sender = started.getBean(JavaMailSenderImpl.class);

				assertThat(sender.getPort()).as("MAIL_PORT '%s'", port).isEqualTo(port.isEmpty() ? 587 : Integer.parseInt(port));
				assertThat(sender.getJavaMailProperties()).as("MAIL_PORT '%s'", port)
					.containsEntry("mail.smtp.starttls.enable", "true")
					.doesNotContainKey("mail.smtp.ssl.enable");
			});
		}
		withHost().run(started -> assertThat(started.getBean(JavaMailSenderImpl.class).getPort()).isEqualTo(587));
	}

	@Test
	void aPortThatIsNoPortStopsTheStart() {
		for (String port : List.of("smtp", "0", "65536", "-25")) {
			withHost("app.notifications.mail.port=" + port).run(started -> {
				assertThat(started).as("MAIL_PORT '%s'", port).hasFailed();
				assertThat(started.getStartupFailure()).as("MAIL_PORT '%s'", port)
					.rootCause()
					.hasMessageContaining("MAIL_PORT");
			});
		}
	}

	@Test
	void connectingReadingAndWritingHaveTenSecondsEach() {
		withHost().run(started -> assertThat(started.getBean(JavaMailSenderImpl.class).getJavaMailProperties())
			.containsEntry("mail.smtp.connectiontimeout", "10000")
			.containsEntry("mail.smtp.timeout", "10000")
			.containsEntry("mail.smtp.writetimeout", "10000"));
	}

	@Test
	void aUserNameTurnsTheLoginOn() {
		withHost("app.notifications.mail.username=onay", "app.notifications.mail.password=gizli-parola").run(started -> {
			JavaMailSenderImpl sender = started.getBean(JavaMailSenderImpl.class);

			assertThat(sender.getUsername()).isEqualTo("onay");
			assertThat(sender.getPassword()).isEqualTo("gizli-parola");
			// the password goes only over TLS: a server that offers no STARTTLS, or a reply it was stripped from, is
			// refused before the login
			assertThat(sender.getJavaMailProperties()).containsEntry("mail.smtp.auth", "true")
				.containsEntry("mail.smtp.starttls.enable", "true")
				.containsEntry("mail.smtp.starttls.required", "true");
		});
		// on 465 the connection is TLS from the first byte, and there is no STARTTLS to require
		withHost("app.notifications.mail.port=465", "app.notifications.mail.username=onay",
				"app.notifications.mail.password=gizli-parola")
			.run(started -> assertThat(started.getBean(JavaMailSenderImpl.class).getJavaMailProperties())
				.containsEntry("mail.smtp.auth", "true")
				.containsEntry("mail.smtp.ssl.enable", "true")
				.doesNotContainKey("mail.smtp.starttls.required"));
		// a relay that takes mail without a login: STARTTLS where the server offers it, and plain text where it does not
		withHost("app.notifications.mail.username=", "app.notifications.mail.password=").run(started -> {
			JavaMailSenderImpl sender = started.getBean(JavaMailSenderImpl.class);

			assertThat(sender.getUsername()).isNull();
			assertThat(sender.getPassword()).isNull();
			assertThat(sender.getJavaMailProperties()).doesNotContainKey("mail.smtp.auth")
				.containsEntry("mail.smtp.starttls.enable", "true")
				.doesNotContainKey("mail.smtp.starttls.required");
		});
	}

	@Test
	void theGreetingTakesTheSendersDomainAndNoHostLookup() {
		// the SMTP transport names itself in EHLO with mail.smtp.localhost, and without it asks the network for the host's
		// name on every send; the sender speaks "smtp" on port 465 too, so mail.smtp.* is what it reads
		withHost().run(started -> assertThat(started.getBean(JavaMailSenderImpl.class).getJavaMailProperties())
			.containsEntry("mail.smtp.localhost", "example.com"));
		withHost("app.notifications.mail.port=465")
			.run(started -> assertThat(started.getBean(JavaMailSenderImpl.class).getJavaMailProperties())
				.containsEntry("mail.smtp.localhost", "example.com"));
	}

	@Test
	void aMessageIdTakesTheSendersDomainAndNoHostLookup() {
		withHost().run(started -> {
			JavaMailSenderImpl sender = started.getBean(JavaMailSenderImpl.class);

			// JavaMail builds the Message-ID from mail.from, and asks the network for the host name without it
			assertThat(sender.getJavaMailProperties()).containsEntry("mail.from", "onay@example.com");
			MimeMessage mail = sender.createMimeMessage();
			mail.saveChanges();
			assertThat(mail.getMessageID()).endsWith("@example.com>");
		});
	}

	@Test
	void theHealthCheckHasNoMailContributor() {
		// application.yml as it is, with Boot's mail health check, which would try the SMTP server on every call
		ApplicationContextRunner configured = new ApplicationContextRunner()
			.withInitializer(new ConfigDataApplicationContextInitializer())
			.withConfiguration(AutoConfigurations.of(MailHealthContributorAutoConfiguration.class))
			.withUserConfiguration(EmailConfiguration.class)
			.withPropertyValues("app.notifications.mail.host=" + HOST, "app.notifications.mail.from=" + FROM);

		configured.run(started -> assertThat(started).hasSingleBean(JavaMailSenderImpl.class)
			.doesNotHaveBean("mailHealthContributor"));
		// what the setting keeps out: the check is there as soon as it is turned on
		configured.withPropertyValues("management.health.mail.enabled=true")
			.run(started -> assertThat(started).hasBean("mailHealthContributor"));
	}

	@Test
	void anEmailIsPlainTextInUtf8ToTheRecipientByName() throws Exception {
		Kept kept = new Kept();
		EmailSender sender = new EmailSender(kept, EmailConfiguration.addressToSendFrom(FROM));

		sender.send("Zeynep Çelik", "approver3@example.com", "Onayınızı bekleyen talep: Güz indirimi",
				"Sayın Zeynep Çelik,\n\nOnayınızı bekleyen yeni bir talep var.");

		MimeMessage mail = kept.messages.getFirst();
		assertThat(kept.messages).hasSize(1);
		InternetAddress to = (InternetAddress) mail.getRecipients(RecipientType.TO)[0];
		assertThat(mail.getRecipients(RecipientType.TO)).hasSize(1);
		assertThat(to.getAddress()).isEqualTo("approver3@example.com");
		assertThat(to.getPersonal()).isEqualTo("Zeynep Çelik");
		InternetAddress from = (InternetAddress) mail.getFrom()[0];
		assertThat(from.getAddress()).isEqualTo("onay@example.com");
		assertThat(from.getPersonal()).isEqualTo("Onay Sistemi");
		assertThat(mail.getSubject()).isEqualTo("Onayınızı bekleyen talep: Güz indirimi");
		// one part, text, with no HTML beside it
		assertThat(mail.getContentType()).isEqualToIgnoringCase("text/plain; charset=UTF-8");
		assertThat(mail.getContent()).isEqualTo("Sayın Zeynep Çelik,\n\nOnayınızı bekleyen yeni bir talep var.");
	}

	@Test
	void aNameWithACommaIsOneRecipient() throws Exception {
		Kept kept = new Kept();
		EmailSender sender = new EmailSender(kept, EmailConfiguration.addressToSendFrom("onay@example.com"));

		sender.send("Çelik, Zeynep \"Zey\"", "approver3@example.com", "Konu", "Metin");

		MimeMessage mail = kept.messages.getFirst();
		assertThat(mail.getRecipients(RecipientType.TO)).singleElement().satisfies(recipient -> {
			assertThat(((InternetAddress) recipient).getAddress()).isEqualTo("approver3@example.com");
			assertThat(((InternetAddress) recipient).getPersonal()).isEqualTo("Çelik, Zeynep \"Zey\"");
		});
	}

	private ApplicationContextRunner withHost(String... settings) {
		return context.withPropertyValues("app.notifications.mail.host=" + HOST, "app.notifications.mail.from=" + FROM)
			.withPropertyValues(settings);
	}

	/**
	 * A sender that keeps what it is handed instead of sending it. It writes the headers of each message as the real
	 * one does before it sends.
	 */
	static final class Kept extends JavaMailSenderImpl {

		final List<MimeMessage> messages = new CopyOnWriteArrayList<>();

		Kept() {
			Properties properties = new Properties();
			properties.setProperty("mail.from", EmailConfiguration.addressToSendFrom(FROM).getAddress());
			setJavaMailProperties(properties);
		}

		@Override
		protected void doSend(MimeMessage[] mimeMessages, Object[] originalMessages) {
			for (MimeMessage message : mimeMessages) {
				try {
					message.saveChanges();
				}
				catch (MessagingException e) {
					throw new MailPreparationException(e);
				}
				messages.add(message);
			}
		}
	}
}

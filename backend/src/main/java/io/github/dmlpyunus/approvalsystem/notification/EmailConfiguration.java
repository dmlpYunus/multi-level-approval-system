package io.github.dmlpyunus.approvalsystem.notification;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.time.Duration;
import java.util.Properties;

/**
 * The installation's SMTP server, from {@code MAIL_HOST}, {@code MAIL_PORT}, {@code MAIL_USERNAME},
 * {@code MAIL_PASSWORD} and {@code MAIL_FROM}, while the host is set: e-mail is the channel's only sender, and without
 * a host nothing sends it, as {@link Channels#sends} says.
 * <p>
 * The sender is the notification's own. Spring Boot makes one only from its own {@code spring.mail} settings, which
 * the installation never sets, and Boot's health check of the server is turned off in {@code application.yml}: a server
 * that is down holds up the e-mails, which are tried again, and not the backend.
 * <p>
 * Port 465 speaks TLS from the start, and any other port asks the server to upgrade with STARTTLS. The user name and
 * the password log in when the user name is set, and the password goes over TLS only: on a port other than 465, a
 * server that offers no STARTTLS, or a reply that STARTTLS was stripped from on the way, is refused before the login,
 * and the e-mail is tried again. A relay that takes mail without a login needs neither, and is written to in plain
 * text where it offers no STARTTLS. A value that is not valid stops the start, and the message names the variable.
 */
@Configuration(proxyBeanMethods = false)
@Conditional(EmailConfiguration.HostSet.class)
class EmailConfiguration {

	static final String HOST = "app.notifications.mail.host";

	static final int DEFAULT_PORT = 587;

	/** The port of SMTP over TLS from the first byte, where every other port upgrades with STARTTLS. */
	static final int TLS_PORT = 465;

	/** How long connecting, reading an answer and writing a command may each take. */
	static final Duration TIMEOUT = Duration.ofSeconds(10);

	@Bean
	JavaMailSenderImpl notificationMailSender(@Value("${" + HOST + "}") String host,
			@Value("${app.notifications.mail.port:}") String port,
			@Value("${app.notifications.mail.username:}") String username,
			@Value("${app.notifications.mail.password:}") String password,
			@Value("${app.notifications.mail.from:}") String from) {
		JavaMailSenderImpl sender = new JavaMailSenderImpl();
		// on port 465 too: the TLS of SMTPS is turned on by the property below, which smtp reads
		sender.setProtocol("smtp");
		sender.setHost(host.strip());
		int number = portOf(port);
		sender.setPort(number);
		sender.setDefaultEncoding(EmailSender.CHARSET);
		Properties properties = sender.getJavaMailProperties();
		String millis = Long.toString(TIMEOUT.toMillis());
		properties.setProperty("mail.smtp.connectiontimeout", millis);
		properties.setProperty("mail.smtp.timeout", millis);
		properties.setProperty("mail.smtp.writetimeout", millis);
		// JavaMail builds each Message-ID from this address, and without it asks the network for the host's name,
		// which can take seconds per e-mail
		// the SMTP greeting names this host with mail.smtp.localhost, and without it asks the network for the host's
		// name on every send; the sender speaks "smtp" even on port 465, so mail.smtp.* is what it reads
		String address = addressToSendFrom(from).getAddress();
		properties.setProperty("mail.from", address);
		properties.setProperty("mail.smtp.localhost", address.substring(address.lastIndexOf('@') + 1));
		if (number == TLS_PORT) {
			properties.setProperty("mail.smtp.ssl.enable", "true");
		}
		else {
			properties.setProperty("mail.smtp.starttls.enable", "true");
		}
		if (!username.isBlank()) {
			sender.setUsername(username);
			sender.setPassword(password);
			properties.setProperty("mail.smtp.auth", "true");
			if (number != TLS_PORT) {
				// without it, a server that does not upgrade is sent the password in clear text
				properties.setProperty("mail.smtp.starttls.required", "true");
			}
		}
		return sender;
	}

	@Bean
	EmailSender emailSender(JavaMailSender mail, @Value("${app.notifications.mail.from:}") String from) {
		return new EmailSender(mail, addressToSendFrom(from));
	}

	/**
	 * The address e-mails are sent from: one address, with a name before it if the installation likes, such as
	 * {@code Approvals <approvals@example.com>}.
	 *
	 * @throws IllegalArgumentException when it is not set, or is not one address
	 */
	static InternetAddress addressToSendFrom(String from) {
		if (from == null || from.isBlank()) {
			throw new IllegalArgumentException("MAIL_FROM must be set when MAIL_HOST is: the address e-mails are sent "
					+ "from, such as Approvals <approvals@example.com>");
		}
		try {
			InternetAddress[] addresses = InternetAddress.parse(from.strip(), true);
			if (addresses.length == 1) {
				addresses[0].validate();
				return addresses[0];
			}
		}
		catch (AddressException e) {
			// worded below, without the parser's text
		}
		throw new IllegalArgumentException("MAIL_FROM must be one e-mail address, such as "
				+ "Approvals <approvals@example.com>");
	}

	/** The port as {@code MAIL_PORT} gives it, and 587 where it is left empty. */
	private static int portOf(String port) {
		if (port == null || port.isBlank()) {
			return DEFAULT_PORT;
		}
		try {
			int number = Integer.parseInt(port.strip());
			if (number >= 1 && number <= 65535) {
				return number;
			}
		}
		catch (NumberFormatException e) {
			// worded below
		}
		throw new IllegalArgumentException("MAIL_PORT must be a port number from 1 to 65535, such as 587");
	}

	/** Whether the installation has a mail host: one that is not blank, as {@link Channels#sends} takes it. */
	static final class HostSet implements Condition {

		@Override
		public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
			return !context.getEnvironment().getProperty(HOST, "").isBlank();
		}
	}
}

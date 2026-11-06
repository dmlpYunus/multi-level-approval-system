package io.github.dmlpyunus.approvalsystem.notification;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.MailException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.io.UnsupportedEncodingException;

/**
 * Sends one e-mail through the installation's SMTP server, which {@link EmailConfiguration} sets up: plain text in
 * UTF-8, with no HTML, from {@code MAIL_FROM} to the recipient by name and address.
 */
class EmailSender {

	static final String CHARSET = "UTF-8";

	private final JavaMailSender mail;
	private final InternetAddress from;

	EmailSender(JavaMailSender mail, InternetAddress from) {
		this.mail = mail;
		this.from = from;
	}

	/**
	 * Sends {@code text} under {@code subject} to {@code name} at {@code address}. The name is taken as it is, a comma
	 * or a quote in it included: it is the name of one recipient.
	 *
	 * @throws MailException when the server did not take the e-mail: it is then tried again
	 */
	void send(String name, String address, String subject, String text) {
		MimeMessage message = mail.createMimeMessage();
		try {
			MimeMessageHelper helper = new MimeMessageHelper(message, false, CHARSET);
			helper.setFrom(from);
			helper.setTo(new InternetAddress(address, name, CHARSET));
			helper.setSubject(subject);
			helper.setText(text, false);
		}
		catch (MessagingException | UnsupportedEncodingException e) {
			throw new MailPreparationException("The e-mail could not be written", e);
		}
		mail.send(message);
	}
}

package io.github.dmlpyunus.approvalsystem.notification;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Which channels have a message written, and which have a real sender. The e-mail sender is there when the installation
 * has a mail host, and the SMS sender when a {@link SmsSender} bean is. The demo data keeps both channels whatever is
 * set up, for the test boxes, which show what would be sent.
 */
@Component
class Channels {

	private final boolean demo;
	private final String mailHost;
	private final ObjectProvider<SmsSender> smsSenders;

	Channels(@Value("${app.demo.enabled}") boolean demo, @Value("${app.notifications.mail.host:}") String mailHost,
			ObjectProvider<SmsSender> smsSenders) {
		this.demo = demo;
		this.mailHost = mailHost;
		this.smsSenders = smsSenders;
	}

	/** Whether the test mailbox and phone are there, for the people to read the messages that nothing sends. */
	boolean testBoxes() {
		return demo;
	}

	/** Whether a message for the channel is of use: the test boxes show it, or a sender sends it. */
	boolean keeps(Channel channel) {
		return demo || sends(channel);
	}

	/** Whether the channel has a real sender: a message for it is then sent, and waits until it is. */
	boolean sends(Channel channel) {
		return switch (channel) {
			case EMAIL -> !mailHost.isBlank();
			case SMS -> smsSenders.stream().findAny().isPresent();
		};
	}
}

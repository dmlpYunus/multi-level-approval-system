package io.github.dmlpyunus.approvalsystem.notification;

/**
 * Sends one text message. A bean of this type is the SMS sender of the installation, and an SMS message waits to be
 * sent only while there is one. The webhook that the installation can be pointed at is one; a class of one's own that
 * is a bean replaces it.
 */
public interface SmsSender {

	/**
	 * Sends {@code text} to {@code phoneNumber}, an international number such as {@code +905551234567}.
	 *
	 * @throws RuntimeException when the message was not handed over: it is then tried again
	 */
	void send(String phoneNumber, String text);
}

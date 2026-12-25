# Notifications

[English](notifications.md) · [Türkçe](notifications.tr.md)

The [README](../README.md#notifications) shows who is told of what, and where. This page has the rest: what a message holds, setting up e-mail and SMS, the test mailbox and phone, delivery and retries, what is kept, and connecting another channel.

A request that needs no approval (level 0) sends no message and raises no alert. A toast is a short notice on the screen, with a button that opens the request; on an alert to the admins, the button opens the pending requests, or the audit trail after a bypass. Browser notifications work only while the tab is open, and show only while it is out of sight; an approver turns them on from the user area of the top bar, and the browser then asks for permission.

**What a message holds.** Only the request's type, its title, its deadline and a link that opens it in the web app (`APP_URL`): no approve button, no details, no requester, no level and no counts. The link is not signed, and it still requires login; in an alert to the admins it opens the page that deals with the alert. The alert of an admin's change is about no request: it holds the change, the name of the user or the system it was made to or the level's number, the name of the admin who made it, and a link to the audit trail, and never a password, a key or a code, nor the new address or number. E-mails are plain text. They are written in `NOTIFICATION_LANGUAGE` (`en` or `tr`), with the deadline in `NOTIFICATION_TIME_ZONE`.

**The test mailbox and phone.** With the demo data, an approver or an admin has a mailbox and a phone in the top bar, each with a count of what is unread among the messages it shows. Each shows that person's own messages and no one else's (the newest 50), written as they would have been sent, in the language of the screen. They need no setup, and work alongside a real sender when there is one.

**E-mail.** Set `MAIL_HOST` and `MAIL_FROM`, and the e-mails go out through that SMTP server; `MAIL_PORT` is 587 unless set. Port 465 uses TLS from the start. Any other port upgrades with STARTTLS when the server offers it, and requires it when `MAIL_USERNAME` is set: without a user name, a server that offers no STARTTLS gets the e-mail in clear text. With `MAIL_USERNAME`, the system logs in, and then only over TLS: a server that offers no STARTTLS is refused, so the password never goes in clear text. A server that uses TLS from the start on a port other than 465, such as 2465, is not supported. Without `MAIL_HOST`, no e-mail is sent. With SendGrid, for example, `MAIL_HOST` is `smtp.sendgrid.net`, `MAIL_USERNAME` is `apikey` and `MAIL_PASSWORD` is the API key.

**SMS.** Set `SMS_WEBHOOK_URL`, and every SMS is `POST`ed there as JSON: `{"to": "+905551234567", "text": "…"}`. With `SMS_WEBHOOK_TOKEN`, the request carries `Authorization: Bearer <token>`, and the receiver knows the gate by that token. Over `http`, the token travels in clear text: use `https` unless the webhook is on the same machine or network. The backend logs a warning at startup when a token goes over `http` to a host that is not written as local: `localhost`, a loopback or private address, or a name without a dot. A 2xx answer counts as sent; any other answer, no answer within 10 seconds, or a redirect is a failure, and the answer's body is never read. A failure's log line and record name neither the address, which may carry the provider's key, nor the token, the number or the text.

**A provider of your own.** Where a webhook does not fit, a bean of your own that implements `SmsSender` sends the SMS instead. Put the class in the `notification` module, beside `SmsSender`, in `backend/src/main/java/io/github/dmlpyunus/approvalsystem/notification/`. Marked `@Primary`, it takes the webhook's place; with no webhook set, it is the sender on its own. A `RuntimeException` says the message was not handed over, and the SMS is tried again.

```java
package io.github.dmlpyunus.approvalsystem.notification;

import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary // takes the place of the webhook
class ProviderSmsSender implements SmsSender {

    @Override
    public void send(String phoneNumber, String text) {
        // call the provider here; throw when it does not take the message
    }
}
```

**Delivery.** One message goes to each recipient and channel. One that fails is tried again after 30 seconds, then after a minute, two, four and so on, up to ten minutes, until the next try would come after the message is of use: the request's deadline, or 24 hours after an alert to the admins was written. It is then given up. A message that was sent is not sent again, unless the outcome of its try was lost, as when the backend stops in the middle of a send: that try is made again after ten minutes, and the message may arrive twice. A message to someone whose account was closed in the meantime is dropped, not sent, and so is a new-request message or a reminder whose request was decided in the meantime, or that its recipient has decided on. A message whose first try comes only after the time it is of use, as after the backend was down, is dropped too: one after the request's deadline, or more than 24 hours after an alert to the admins was written. An alert to the admins goes out whatever became of the request. A provider that fails or hangs holds up neither a decision nor the other channel.

**What is kept.** A message is a row of the `notification_message` table, sent or not, with its recipient's name and address and the request's type, title and deadline, or, for the alert of an admin's change, who made which change to what. A job deletes a row `NOTIFICATION_RETENTION` (default `90d`) after it was written, once it is settled: anything that no longer waits to be sent. A message that still waits to be sent is never deleted, however old. The test mailbox's and phone's messages are rows of the same table.

Another channel, a chat for example, connects in one of two places:

- **Kafka, from outside.** Every event of the approval engine is published to the `approval-events` topic ([Read every event: Kafka](integration.md#read-every-event-kafka)). `ApprovalRequested` carries the eligible approvers' user ids, the deadline, the title and the details; other events report each decision and how the request ended, and `ApprovalReminderDue`, when half and when 90% of the time has passed, carries the user ids of the approvers who have not decided. A chat service can subscribe to the topic and post its messages without a change to this application.
- **A listener, inside.** A new channel is one more listener in the `notification` module, next to the ones that turn events into live updates (`LiveMessages`) and into e-mail and SMS messages (`MessagePlanner`).

package io.github.dmlpyunus.approvalsystem.notification;

/**
 * How many messages of each box the person has not read.
 *
 * @param email the e-mails
 * @param sms the SMS messages
 */
record Unread(int email, int sms) {
}

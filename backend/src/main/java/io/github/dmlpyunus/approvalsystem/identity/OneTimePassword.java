package io.github.dmlpyunus.approvalsystem.identity;

import java.security.SecureRandom;

/**
 * The password that an admin hands to a person who is new, or whose password was reset, for the person to replace with
 * one of their own at their first login: 16 characters in four groups of four, joined by hyphens, such as
 * {@code k7mq-2xte-p9rw-hn4c}. The characters are drawn from an alphabet of 31 by a {@link SecureRandom}, which is
 * almost 80 bits. The alphabet leaves out the characters that are taken for one another when a password is read out or
 * copied by hand: i, l and o, 0 and 1.
 */
final class OneTimePassword {

	/** The lower-case letters and the digits, without i, l and o, and without 0 and 1. */
	static final String ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789";

	private static final int GROUPS = 4;

	private static final int GROUP_LENGTH = 4;

	private static final SecureRandom RANDOM = new SecureRandom();

	private OneTimePassword() {
	}

	/** A new password. Nothing is remembered of it here. */
	static String generate() {
		StringBuilder password = new StringBuilder();
		for (int group = 0; group < GROUPS; group++) {
			if (group > 0) {
				password.append('-');
			}
			for (int position = 0; position < GROUP_LENGTH; position++) {
				password.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
			}
		}
		return password.toString();
	}
}

package io.github.dmlpyunus.approvalsystem.identity;

import java.io.ByteArrayOutputStream;

/**
 * The Base32 of RFC 4648 that authenticator apps take a setup key in: the letters A to Z and the digits 2 to 7, upper
 * case, without padding.
 */
final class Base32 {

	private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

	/** Each character stands for five bits. */
	private static final int BITS = 5;

	/** A key is shown this many characters at a time. */
	private static final int GROUP = 4;

	private Base32() {
	}

	static String encode(byte[] bytes) {
		StringBuilder text = new StringBuilder();
		// the bits taken from the input and not written yet, in the low bits of the buffer
		int buffer = 0;
		int pending = 0;
		for (byte value : bytes) {
			buffer = (buffer << Byte.SIZE) | (value & 0xFF);
			pending += Byte.SIZE;
			while (pending >= BITS) {
				text.append(ALPHABET.charAt((buffer >> (pending - BITS)) & 0x1F));
				pending -= BITS;
			}
			buffer &= (1 << pending) - 1;
		}
		if (pending > 0) {
			// the last character is filled up with zero bits on the right
			text.append(ALPHABET.charAt((buffer << (BITS - pending)) & 0x1F));
		}
		return text.toString();
	}

	/**
	 * The text in groups of four characters with a space between them, the last group shorter if need be: how a setup
	 * key is shown to be typed into an app. {@link #decode} reads it back.
	 */
	static String inGroupsOfFour(String text) {
		StringBuilder grouped = new StringBuilder(text.length() + text.length() / GROUP);
		for (int start = 0; start < text.length(); start += GROUP) {
			if (start > 0) {
				grouped.append(' ');
			}
			grouped.append(text, start, Math.min(start + GROUP, text.length()));
		}
		return grouped.toString();
	}

	/**
	 * Reads what {@link #encode} writes, ignoring spaces, so that a key shown in groups reads back, and the case of the
	 * letters. Only the ASCII letters change case: {@code Character.toUpperCase} would read a Turkish dotless i as an I,
	 * and {@code String.toUpperCase} fails on a lower-case i when the machine's default locale is Turkish.
	 *
	 * @throws IllegalArgumentException for a character outside the alphabet. The message never repeats the text,
	 * which may be a secret.
	 */
	static byte[] decode(String text) {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		// the bits read from the input and not written as a byte yet, in the low bits of the buffer
		int buffer = 0;
		int pending = 0;
		for (int i = 0; i < text.length(); i++) {
			char character = text.charAt(i);
			if (character == ' ') {
				continue;
			}
			char upper = character >= 'a' && character <= 'z' ? (char) (character - ('a' - 'A')) : character;
			int value = ALPHABET.indexOf(upper);
			if (value < 0) {
				throw new IllegalArgumentException("A Base32 text has only the letters A to Z and the digits 2 to 7");
			}
			buffer = (buffer << BITS) | value;
			pending += BITS;
			if (pending >= Byte.SIZE) {
				bytes.write((buffer >> (pending - Byte.SIZE)) & 0xFF);
				pending -= Byte.SIZE;
				buffer &= (1 << pending) - 1;
			}
		}
		return bytes.toByteArray();
	}
}

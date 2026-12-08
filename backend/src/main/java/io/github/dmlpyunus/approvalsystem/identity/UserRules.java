package io.github.dmlpyunus.approvalsystem.identity;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * What the text of a user's account may look like. The patterns and limits are constants so that annotations can use
 * them, as the request bodies of the user screens do; {@link #problems} checks the same rules where there is no body
 * to annotate, such as the first admin from the environment.
 */
final class UserRules {

	/**
	 * Three to 32 characters: lower-case letters, digits, dots, underscores and hyphens, the first a letter or a digit.
	 */
	static final String USERNAME = "[a-z0-9][a-z0-9._-]{2,31}";

	/** The international form: a plus sign, then 8 to 15 digits, the first not a zero. */
	static final String PHONE = "\\+[1-9][0-9]{7,14}";

	static final int NAME_MAX = 80;

	static final int EMAIL_MAX = 120;

	/** The fewest characters of a password that a person may choose, or that the first admin may start with. */
	static final int PASSWORD_MIN = 10;

	/**
	 * The most bytes of UTF-8 that a password may take, which is all that BCrypt hashes of it: Spring Security refuses a
	 * longer one when it is hashed, and reads only this much of it when it is checked.
	 */
	static final int PASSWORD_MAX_BYTES = 72;

	/**
	 * Text without a NUL character: PostgreSQL takes none in text, and a password with one would be refused by the
	 * login, so that whoever chose it could never log in.
	 */
	static final String NO_NUL = "[^\\u0000]*";

	/** A word of an address before the at sign: letters, digits and the symbols that RFC 5322 allows in an atom. */
	private static final String ATOM = "[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+";

	/** A part of the domain: letters and digits, with single hyphens or longer runs of them between, never at the ends. */
	private static final String LABEL = "[A-Za-z0-9]+(?:-+[A-Za-z0-9]+)*";

	/**
	 * An e-mail address, in ASCII: words of {@code ATOM} separated by single dots, an at sign, and a domain of at least
	 * two labels separated by single dots. That keeps out what a slip of typing makes of an address, such as two dots in
	 * a row, a dot at the end of a part, a hyphen at the end of a label, and a domain with one part; and it keeps out
	 * every kind of white space and every control character, because it says what is allowed and not what is not,
	 * which a negated class such as {@code [^@\s]} does not reach for a no-break space. Quoted words, comments, angle
	 * brackets and letters outside ASCII are not allowed, and nothing here says whether the address exists.
	 * <p>
	 * The text must also be no longer than {@link #EMAIL_MAX} characters, and that is looked at first: a long text is
	 * turned away at once, and the repetitions below, which Java works out one level of recursion at a time, never see
	 * more than that. For annotations as well as {@link #problems}: {@code @Pattern(regexp = UserRules.EMAIL)}.
	 */
	static final String EMAIL = "(?=.{1," + EMAIL_MAX + "}\\z)" + ATOM + "(?:\\." + ATOM + ")*@" + LABEL + "(?:\\." + LABEL
			+ ")+";

	private static final Pattern EMAIL_FORMAT = Pattern.compile(EMAIL);

	private static final Pattern WITHOUT_NUL = Pattern.compile(NO_NUL);

	private static final Pattern USERNAME_FORMAT = Pattern.compile(USERNAME);

	private static final Pattern PHONE_FORMAT = Pattern.compile(PHONE);

	private UserRules() {
	}

	/**
	 * What is wrong with these four values: a phrase for each one that is missing or does not follow the rules above,
	 * such as "the phone number is missing", so that they read in a list. None when all four are fine. A phrase never
	 * repeats a value.
	 */
	static List<String> problems(String username, String name, String email, String phone) {
		List<String> problems = new ArrayList<>();
		if (isMissing(username)) {
			problems.add("the username is missing");
		}
		else if (!USERNAME_FORMAT.matcher(username).matches()) {
			problems.add("the username must be 3 to 32 characters: lower-case letters, digits, dots, underscores "
					+ "and hyphens, the first a letter or a digit");
		}
		if (isMissing(name)) {
			problems.add("the name is missing");
		}
		else if (!isWithoutNul(name)) {
			problems.add("the name must not contain a NUL character");
		}
		else if (name.length() > NAME_MAX) {
			problems.add("the name must be at most " + NAME_MAX + " characters");
		}
		if (isMissing(email)) {
			problems.add("the e-mail address is missing");
		}
		else if (email.length() > EMAIL_MAX) {
			problems.add("the e-mail address must be at most " + EMAIL_MAX + " characters");
		}
		else if (!EMAIL_FORMAT.matcher(email).matches()) {
			problems.add("the e-mail address is not valid");
		}
		if (isMissing(phone)) {
			problems.add("the phone number is missing");
		}
		else if (!PHONE_FORMAT.matcher(phone).matches()) {
			problems.add("the phone number must be in international form, like +905551234567");
		}
		return problems;
	}

	/**
	 * Whether BCrypt hashes the whole of a password: it takes at most {@value #PASSWORD_MAX_BYTES} bytes of it in UTF-8.
	 * Nobody may choose a longer one, and checked against a hash it would be read as its first bytes alone, so it is
	 * refused as wrong without being checked. A character outside ASCII takes two to four bytes, so this is not a count
	 * of characters. How many characters a password must have is another rule, {@link #PASSWORD_MIN}.
	 */
	static boolean fitsTheHash(CharSequence password) {
		// no character takes less than a byte, so a text of more characters than that is too long, and is not counted
		return password.length() <= PASSWORD_MAX_BYTES
				&& password.toString().getBytes(StandardCharsets.UTF_8).length <= PASSWORD_MAX_BYTES;
	}

	/** Whether the text holds no NUL character, see {@link #NO_NUL}. */
	static boolean isWithoutNul(CharSequence text) {
		return WITHOUT_NUL.matcher(text).matches();
	}

	/** Whether a value was not given: not set, or only white space. */
	static boolean isMissing(String value) {
		return value == null || value.isBlank();
	}
}

package io.github.dmlpyunus.approvalsystem.identity;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * What the text of a user's account may look like. The patterns and limits are constants so that annotations can use
 * them, as the request bodies of the user screens do; {@link #problems} checks the same rules where there is no body
 * to annotate, such as the first admin from the environment.
 */
final class UserRules {

	/** Three to 32 characters: lower-case letters, digits, dots, underscores and hyphens, the first a letter or a digit. */
	static final String USERNAME = "[a-z0-9][a-z0-9._-]{2,31}";

	/** The international form: a plus sign, then 8 to 15 digits, the first not a zero. */
	static final String PHONE = "\\+[1-9][0-9]{7,14}";

	static final int NAME_MAX = 80;

	static final int EMAIL_MAX = 120;

	/** The shortest password a person may choose, and the shortest the first admin may start with. */
	static final int PASSWORD_MIN = 10;

	static final int PASSWORD_MAX = 128;

	/**
	 * Text without a NUL character: PostgreSQL takes none in text, and a password with one would be refused by the
	 * login, so that whoever chose it could never log in.
	 */
	static final String NO_NUL = "[^\\u0000]*";

	/** Something before and after a single at sign, and no white space: the check {@code @Email} makes. */
	private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+");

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
		else if (name.length() > NAME_MAX) {
			problems.add("the name must be at most " + NAME_MAX + " characters");
		}
		if (isMissing(email)) {
			problems.add("the e-mail address is missing");
		}
		else if (!EMAIL.matcher(email).matches()) {
			problems.add("the e-mail address is not valid");
		}
		else if (email.length() > EMAIL_MAX) {
			problems.add("the e-mail address must be at most " + EMAIL_MAX + " characters");
		}
		if (isMissing(phone)) {
			problems.add("the phone number is missing");
		}
		else if (!PHONE_FORMAT.matcher(phone).matches()) {
			problems.add("the phone number must be in international form, like +905551234567");
		}
		return problems;
	}

	/** Whether a value was not given: not set, or only white space. */
	static boolean isMissing(String value) {
		return value == null || value.isBlank();
	}
}

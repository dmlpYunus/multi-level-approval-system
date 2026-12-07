package io.github.dmlpyunus.approvalsystem.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationStyle;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What the installation sets for its messages, from {@code APP_URL}, {@code NOTIFICATION_LANGUAGE} and
 * {@code NOTIFICATION_TIME_ZONE} and {@code NOTIFICATION_RETENTION}: the address of the web app that a message links
 * to, the language the real senders write in and the time zone they show a deadline in, and how long a settled message
 * is kept. A value that is not valid stops the application from starting, and the message names the variable, so that
 * nobody learns from a link that does not open that the address was wrong.
 * <p>
 * The four are kept as the text they were set to, so that a refusal can be worded here: a time zone or a duration that
 * is bound to a {@link ZoneId} by the framework fails with a message that does not say which variable it came from.
 * {@link #locale()} and {@link #zone()} are the values to use.
 *
 * @param appUrl the address of the web app, an absolute {@code http} or {@code https} URL without a trailing
 * {@code /}, so that a path can follow it
 * @param language {@code en} or {@code tr}
 * @param timeZone the id of a time zone, such as {@code UTC} or {@code Europe/Istanbul}
 * @param retention how long a message is kept once it is settled, a duration longer than zero, such as {@code 90d}
 */
@ConfigurationProperties("app.notifications")
record NotificationSettings(String appUrl, String language, String timeZone, String retention) {

	private static final Set<String> LANGUAGES = Set.of("en", "tr");

	/** A host name with an optional port, for a host that {@link URI} does not take as one, such as {@code my_host}. */
	private static final Pattern HOST_AND_PORT = Pattern.compile("[A-Za-z0-9._-]+(:\\d+)?");

	/**
	 * @throws IllegalArgumentException when a value is not valid, with a phrase for each that names its variable
	 */
	NotificationSettings {
		List<String> problems = new ArrayList<>();
		if (!isWebAddress(appUrl)) {
			problems.add("APP_URL must be an absolute http or https URL with a host, without a user name, a query or a "
					+ "fragment, such as http://localhost:4200");
		}
		else {
			appUrl = withoutTrailingSlashes(appUrl);
		}
		if (language == null || !LANGUAGES.contains(language)) {
			problems.add("NOTIFICATION_LANGUAGE must be en or tr");
		}
		if (!isZone(timeZone)) {
			problems.add("NOTIFICATION_TIME_ZONE must be a time zone, such as UTC or Europe/Istanbul");
		}
		if (!isPositiveDuration(retention)) {
			problems.add("NOTIFICATION_RETENTION must be a duration longer than zero, such as 90d or 720h");
		}
		if (!problems.isEmpty()) {
			throw new IllegalArgumentException("The notification settings are not valid: " + String.join("; ", problems));
		}
	}

	/** The language the real senders write in. */
	Locale locale() {
		return Locale.forLanguageTag(language);
	}

	/** The time zone the real senders show a deadline in. */
	ZoneId zone() {
		return ZoneId.of(timeZone);
	}

	/** How long a message is kept once it is settled. */
	Duration retentionPeriod() {
		return DurationStyle.detectAndParse(retention);
	}

	/**
	 * Whether {@code value} is an address that a path can follow: absolute, {@code http} or {@code https}, with a host,
	 * and with no user name or password, which a link in a message must not carry, and no query or fragment, which the
	 * path would end up inside.
	 */
	private static boolean isWebAddress(String value) {
		if (value == null) {
			return false;
		}
		try {
			URI uri = new URI(value);
			String scheme = uri.getScheme();
			String authority = uri.getRawAuthority();
			// URI parses no user info out of a registry-based authority, so the @ is what is looked for
			return scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
					&& authority != null && authority.indexOf('@') < 0
					&& (uri.getHost() != null || HOST_AND_PORT.matcher(authority).matches())
					&& uri.getRawQuery() == null && uri.getRawFragment() == null;
		}
		catch (URISyntaxException e) {
			return false;
		}
	}

	private static String withoutTrailingSlashes(String value) {
		int end = value.length();
		while (end > 0 && value.charAt(end - 1) == '/') {
			end--;
		}
		return value.substring(0, end);
	}

	private static boolean isPositiveDuration(String value) {
		if (value == null) {
			return false;
		}
		try {
			return DurationStyle.detectAndParse(value).isPositive();
		}
		catch (IllegalArgumentException e) {
			return false;
		}
	}

	private static boolean isZone(String value) {
		if (value == null) {
			return false;
		}
		try {
			ZoneId.of(value);
			return true;
		}
		catch (DateTimeException e) {
			return false;
		}
	}
}

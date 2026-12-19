package com.jobhunt.drafting.template;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The drafts' placeholders (the application email's and the referral note's and message's) and how they are filled: in one pass over the template, so a value that
 * itself contains {@code {…}} is never filled again (and then fails the "every placeholder filled" check).
 */
public final class Placeholders {

	public static final String ROLE_TITLE = "role_title";

	public static final String COMPANY = "company";

	public static final String FIRST_NAME = "first_name";

	public static final String POSTED_ON_SOURCE = "posted_on_source";

	public static final String MATCH_POINT_1 = "match_point_1";

	public static final String MATCH_POINT_2 = "match_point_2";

	public static final String LOCATION_LINE = "location_line";

	public static final String SIGNATURE = "signature";

	/** The posting's link in the referral message. */
	public static final String JOB_URL = "job_url";

	/** The source's id for the job in the referral message. */
	public static final String JOB_ID = "job_id";

	/** The profile's {@code locations.base_city}, as it spells it, in the application email. */
	public static final String BASE_CITY = "base_city";

	/** The profile's {@code availability} phrase, in the application email. */
	public static final String AVAILABILITY = "availability";

	/** The only placeholders ever filled. */
	public static final List<String> ALL = List.of(ROLE_TITLE, COMPANY, FIRST_NAME, POSTED_ON_SOURCE, MATCH_POINT_1,
			MATCH_POINT_2, LOCATION_LINE, SIGNATURE, JOB_URL, JOB_ID, BASE_CITY, AVAILABILITY);

	private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-z0-9_]+)}");

	private Placeholders() {
	}

	/**
	 * {@code template} with each of {@link #ALL} that {@code values} has replaced by its value; any other
	 * {@code {name}} is left as it is.
	 */
	public static String fill(String template, Map<String, String> values) {
		Objects.requireNonNull(template, "template");
		Matcher matcher = PLACEHOLDER.matcher(template);
		StringBuilder filled = new StringBuilder();
		while (matcher.find()) {
			String name = matcher.group(1);
			String value = ALL.contains(name) ? values.get(name) : null;
			matcher.appendReplacement(filled, Matcher.quoteReplacement(value != null ? value : matcher.group()));
		}
		matcher.appendTail(filled);
		return filled.toString();
	}

}

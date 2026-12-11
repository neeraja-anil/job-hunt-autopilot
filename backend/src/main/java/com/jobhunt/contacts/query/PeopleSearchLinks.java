package com.jobhunt.contacts.query;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

import com.jobhunt.contacts.PeopleSearchLink;

/**
 * LinkedIn People searches for a company (CAP-4, and CAP-6 for referrals). The URLs are only text for the user to open: nothing here, or
 * anywhere in the app, requests LinkedIn (AD-9). The search wording lives only here, never in the database, so
 * changing it needs no migration.
 */
final class PeopleSearchLinks {

	static final String BASE_URL = "https://www.linkedin.com/search/results/people/";

	static final String RECRUITERS = "(recruiter OR \"talent acquisition\" OR HR)";

	static final String MANAGERS = "(\"engineering manager\" OR \"hiring manager\" OR \"tech lead\")";

	/** Engineering titles, for "Engineers there" (CAP-6). */
	static final String ENGINEERS = "(\"software engineer\" OR developer OR backend OR \"full stack\")";

	/** LinkedIn's network filter: 1st and 2nd degree connections, as the JSON list LinkedIn's own links use. */
	static final String NETWORK = "[\"F\",\"S\"]";

	private PeopleSearchLinks() {
	}

	/** A trailing legal form: Pvt, Private, Ltd, Limited, LLP, Inc, Co or "& Co", each with an optional dot. */
	private static final Pattern LEGAL_SUFFIX = Pattern
		.compile("(?i)[\\s,]+(?:&\\s*co|pvt|private|ltd|limited|llp|inc|co)\\.?$");

	/**
	 * Recruiters and HR, then hiring managers, each with {@code keywords} set to the quoted company name and the
	 * terms; none for a blank company.
	 */
	static List<PeopleSearchLink> forCompany(String company) {
		String name = searchName(company);
		if (name.isEmpty()) {
			return List.of();
		}
		return List.of(new PeopleSearchLink("Recruiters and HR", url(name, RECRUITERS)),
				new PeopleSearchLink("Hiring and engineering managers", url(name, MANAGERS)));
	}

	/**
	 * The referral searches (CAP-6): "People you know there", the quoted company name with {@code network} set to
	 * {@value #NETWORK}, then "Engineers there", the quoted company name and {@value #ENGINEERS}; none for a blank
	 * company.
	 */
	static List<PeopleSearchLink> referralsAt(String company) {
		String name = searchName(company);
		if (name.isEmpty()) {
			return List.of();
		}
		return List.of(
				new PeopleSearchLink("People you know there",
						BASE_URL + "?keywords=" + encode("\"" + name + "\"") + "&network=" + encode(NETWORK)),
				new PeopleSearchLink("Engineers there", url(name, ENGINEERS)));
	}

	/**
	 * The name people list as their employer: whitespace collapsed, quotes dropped and trailing legal forms removed
	 * ("Nuvento Pvt. Ltd." is "Nuvento").
	 */
	static String searchName(String company) {
		String name = company == null ? "" : company.replace("\"", " ").strip().replaceAll("\\s+", " ");
		String shorter = LEGAL_SUFFIX.matcher(name).replaceFirst("").strip();
		while (!shorter.isEmpty() && !shorter.equals(name)) {
			name = shorter;
			shorter = LEGAL_SUFFIX.matcher(name).replaceFirst("").strip();
		}
		return name;
	}

	private static String url(String company, String terms) {
		return BASE_URL + "?keywords=" + encode("\"" + company + "\" " + terms);
	}

	/** Percent-encoded; spaces become {@code %20}, never {@code +}. */
	static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
	}

}

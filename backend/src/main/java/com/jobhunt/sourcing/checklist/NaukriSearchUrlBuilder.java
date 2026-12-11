package com.jobhunt.sourcing.checklist;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Naukri job search. Parameter codes come from public URL conventions, not official documentation; each is a named
 * constant so a correction is a one-line change (plus its test). Naukri is India-only, so remote links carry no
 * location.
 * <p>
 * Naukri's search page reads the keywords and location from the path ({@code /java-developer-jobs-in-kochi}); a
 * bare {@code /jobs?l=Kochi} drops the location. The path is built from slugs, and {@code k} and {@code l} repeat the
 * exact values.
 */
final class NaukriSearchUrlBuilder implements SearchUrlBuilder {

	static final String BASE_URL = "https://www.naukri.com/";

	/** {@code jobAge}: freshness in days. {@code 1} is the last 24 hours. */
	static final String POSTED_LAST_24H = "1";

	/** {@code wfhType}: work mode, repeated once per mode. */
	static final String WORK_MODE_OFFICE = "0";

	static final String WORK_MODE_REMOTE = "2";

	static final String WORK_MODE_HYBRID = "3";

	/** Separator between search terms in {@code k}. */
	static final String TERM_SEPARATOR = ", ";

	@Override
	public SearchSite site() {
		return SearchSite.NAUKRI;
	}

	@Override
	public String remote(List<String> searchTerms) {
		return BASE_URL + slug(searchTerms) + "-jobs" + new QueryString().add("k", keywords(searchTerms))
			.add("jobAge", POSTED_LAST_24H)
			.add("wfhType", WORK_MODE_REMOTE);
	}

	@Override
	public String onsiteHybrid(List<String> searchTerms, String location) {
		return BASE_URL + slug(searchTerms) + "-jobs-in-" + slug(location)
				+ new QueryString().add("k", keywords(searchTerms))
			.add("l", location)
			.add("jobAge", POSTED_LAST_24H)
			.add("wfhType", WORK_MODE_OFFICE)
			.add("wfhType", WORK_MODE_HYBRID);
	}

	@Override
	public String remoteLabel() {
		return "Remote";
	}

	/** {@code Java Developer, Spring Boot Developer}. */
	static String keywords(List<String> searchTerms) {
		return String.join(TERM_SEPARATOR, searchTerms);
	}

	/** {@code java-developer-spring-boot-developer}: each term slugged, then hyphen-joined. */
	static String slug(List<String> searchTerms) {
		return searchTerms.stream().map(NaukriSearchUrlBuilder::slug).filter(s -> !s.isEmpty())
			.collect(Collectors.joining("-"));
	}

	/** {@code Kochi & Kollam} becomes {@code kochi-kollam}: lower case, every non-alphanumeric run one hyphen. */
	static String slug(String value) {
		return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
	}

}

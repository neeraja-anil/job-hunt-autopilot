package com.jobhunt.sourcing.checklist;

import java.util.List;

/**
 * Indeed India job search. Indeed is assisted-only (AD-9): the platform HTTP client refuses every {@code indeed.*}
 * host, so these URLs are only ever opened by the user. Parameter names come from Indeed's public search URLs, not
 * official documentation; each is a named constant so a correction is a one-line change (plus its test).
 * <p>
 * Indeed has no stable public parameter for on-site or hybrid, so a city link covers every work mode in that city;
 * its label says so.
 */
final class IndeedSearchUrlBuilder implements SearchUrlBuilder {

	static final String BASE_URL = "https://in.indeed.com/jobs";

	/** {@code fromage}: days since posting. {@code 1} is the last 24 hours. */
	static final String POSTED_LAST_24H = "1";

	/** {@code sort}: {@code date} is most recent first. */
	static final String SORT_MOST_RECENT = "date";

	/** Indeed's location for remote roles. */
	static final String REMOTE_LOCATION = "Remote";

	@Override
	public SearchSite site() {
		return SearchSite.INDEED;
	}

	@Override
	public String remote(List<String> searchTerms) {
		return url(searchTerms, REMOTE_LOCATION);
	}

	@Override
	public String onsiteHybrid(List<String> searchTerms, String location) {
		return url(searchTerms, location);
	}

	@Override
	public String remoteLabel() {
		return "Remote";
	}

	@Override
	public String locationLabel(String location) {
		return location + " (any work mode)";
	}

	private static String url(List<String> searchTerms, String location) {
		return BASE_URL + new QueryString().add("q", LinkedInSearchUrlBuilder.keywords(searchTerms))
			.add("l", location)
			.add("fromage", POSTED_LAST_24H)
			.add("sort", SORT_MOST_RECENT);
	}

}

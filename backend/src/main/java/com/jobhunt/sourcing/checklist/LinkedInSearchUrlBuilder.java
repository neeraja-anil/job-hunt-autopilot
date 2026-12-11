package com.jobhunt.sourcing.checklist;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * LinkedIn job search. Parameter codes come from public URL conventions, not official documentation; each is a named
 * constant so a correction is a one-line change (plus its test).
 */
final class LinkedInSearchUrlBuilder implements SearchUrlBuilder {

	static final String BASE_URL = "https://www.linkedin.com/jobs/search/";

	/** {@code f_TPR}: time posted, in seconds. {@code r86400} is the last 24 hours. */
	static final String POSTED_LAST_24H = "r86400";

	/** {@code f_WT}: workplace type. */
	static final String WORK_TYPE_ONSITE = "1";

	static final String WORK_TYPE_REMOTE = "2";

	static final String WORK_TYPE_HYBRID = "3";

	/** {@code sortBy}: {@code DD} is most recent first. */
	static final String SORT_MOST_RECENT = "DD";

	/** Remote links search every country (remote scope "any"). */
	static final String REMOTE_LOCATION = "Worldwide";

	/**
	 * {@code distance}: search radius around a {@code geoId}, in miles. Sent only with a geoId, which pins the city
	 * (LinkedIn resolves a bare {@code location} name loosely: "Kochi" alone shows Bangalore jobs).
	 */
	static final String GEO_DISTANCE = "50";

	private final Map<String, String> geoIds;

	/** No place has a geoId: every link is name-only. */
	LinkedInSearchUrlBuilder() {
		this(Map.of());
	}

	/**
	 * @param geoIds the profile's {@code locations.linkedin_geo_ids}: LinkedIn geoId by on-site/hybrid place
	 */
	LinkedInSearchUrlBuilder(Map<String, String> geoIds) {
		this.geoIds = Map.copyOf(geoIds);
	}

	@Override
	public SearchSite site() {
		return SearchSite.LINKEDIN;
	}

	@Override
	public String remote(List<String> searchTerms) {
		return url(searchTerms, REMOTE_LOCATION, WORK_TYPE_REMOTE, null);
	}

	/** With the place's geoId, when the profile gives one, plus a {@value #GEO_DISTANCE} radius. */
	@Override
	public String onsiteHybrid(List<String> searchTerms, String location) {
		return url(searchTerms, location, WORK_TYPE_ONSITE + "," + WORK_TYPE_HYBRID, geoIds.get(location));
	}

	@Override
	public String remoteLabel() {
		return "Remote (" + REMOTE_LOCATION + ")";
	}

	/** {@code "Java Developer" OR "Spring Boot Developer"}. */
	static String keywords(List<String> searchTerms) {
		return searchTerms.stream().map(term -> '"' + term + '"').collect(Collectors.joining(" OR "));
	}

	private static String url(List<String> searchTerms, String location, String workTypes, String geoId) {
		QueryString query = new QueryString().add("keywords", keywords(searchTerms))
			.add("location", location)
			.add("f_TPR", POSTED_LAST_24H)
			.add("f_WT", workTypes)
			.add("sortBy", SORT_MOST_RECENT);
		if (geoId != null) {
			query.add("geoId", geoId).add("distance", GEO_DISTANCE);
		}
		return BASE_URL + query;
	}

}

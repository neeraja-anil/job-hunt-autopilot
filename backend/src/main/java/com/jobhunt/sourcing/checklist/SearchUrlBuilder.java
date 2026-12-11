package com.jobhunt.sourcing.checklist;

import java.util.List;

/**
 * Builds one site's job-search URL, filtered to the last 24 hours, a work mode and a location (AD-21). URLs are only
 * built as text for the user to open; nothing here, or anywhere in the app, requests them (AD-9).
 */
interface SearchUrlBuilder {

	SearchSite site();

	/** Remote roles matching any of {@code searchTerms}. */
	String remote(List<String> searchTerms);

	/** On-site or hybrid roles in {@code location} matching any of {@code searchTerms}. */
	String onsiteHybrid(List<String> searchTerms, String location);

	/** Label for the remote link. */
	String remoteLabel();

	/** Label for the on-site or hybrid link in {@code location}. */
	default String locationLabel(String location) {
		return location + " (on-site or hybrid)";
	}

}

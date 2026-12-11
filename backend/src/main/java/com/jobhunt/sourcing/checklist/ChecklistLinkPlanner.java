package com.jobhunt.sourcing.checklist;

import java.util.ArrayList;
import java.util.List;

import com.jobhunt.profile.CandidateProfile;

/**
 * Plans a day's links from the profile: for each site, one remote link plus one on-site/hybrid link per
 * {@code locations.onsite_hybrid} entry, each OR-combining every search term. LinkedIn links also carry the place's
 * {@code locations.linkedin_geo_ids} entry, when it has one.
 */
final class ChecklistLinkPlanner {

	private ChecklistLinkPlanner() {
	}

	record PlannedLink(SearchSite site, String label, String url) {
	}

	static List<PlannedLink> plan(CandidateProfile profile) {
		List<String> terms = profile.searchTerms();
		List<SearchUrlBuilder> builders = List.of(new LinkedInSearchUrlBuilder(profile.locations().linkedinGeoIds()),
				new NaukriSearchUrlBuilder(), new IndeedSearchUrlBuilder());
		List<PlannedLink> links = new ArrayList<>();
		for (SearchUrlBuilder builder : builders) {
			links.add(new PlannedLink(builder.site(), builder.remoteLabel(), builder.remote(terms)));
			for (String location : profile.locations().onsiteHybrid()) {
				links.add(new PlannedLink(builder.site(), builder.locationLabel(location),
						builder.onsiteHybrid(terms, location)));
			}
		}
		return List.copyOf(links);
	}

}

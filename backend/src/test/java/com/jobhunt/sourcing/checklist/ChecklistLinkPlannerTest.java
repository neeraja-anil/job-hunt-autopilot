package com.jobhunt.sourcing.checklist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.CandidateProfile.ExperienceRange;
import com.jobhunt.profile.CandidateProfile.Exclusions;
import com.jobhunt.profile.CandidateProfile.Fact;
import com.jobhunt.profile.CandidateProfile.Locations;
import com.jobhunt.profile.CandidateProfile.RemoteScope;
import com.jobhunt.profile.CandidateProfile.Thresholds;
import com.jobhunt.profile.internal.TestProfiles;
import com.jobhunt.sourcing.checklist.ChecklistLinkPlanner.PlannedLink;
import org.junit.jupiter.api.Test;

class ChecklistLinkPlannerTest {

	static CandidateProfile profile(List<String> searchTerms, List<String> onsiteHybrid) {
		return profile(searchTerms, new Locations(RemoteScope.ANY, onsiteHybrid, "Kochi"));
	}

	static CandidateProfile profile(List<String> searchTerms, Locations locations) {
		return new CandidateProfile("v1", List.of(new Fact("java", "Java 17.")), searchTerms,
				new Exclusions(List.of(), List.of(), List.of()), new ExperienceRange(2, 6), BigDecimal.valueOf(7),
				locations, new Thresholds(40, 60), CandidateProfile.KeywordScoring.DEFAULTS, "can join immediately");
	}

	@Test
	void onlyLinkedInLinksForPlacesWithAGeoIdChange() {
		List<String> terms = List.of("Java Developer");
		List<String> places = List.of("Kochi", "Bangalore", "Kerala");
		List<PlannedLink> without = ChecklistLinkPlanner.plan(profile(terms, places));
		List<PlannedLink> with = ChecklistLinkPlanner.plan(profile(terms,
				new Locations(RemoteScope.ANY, places, Map.of("Kochi", "100100512", "Bangalore", "105214831"), "Kochi")));

		assertThat(with).hasSameSizeAs(without);
		for (int i = 0; i < with.size(); i++) {
			PlannedLink link = with.get(i);
			PlannedLink before = without.get(i);
			assertThat(link.label()).isEqualTo(before.label());
			boolean pinned = link.site() == SearchSite.LINKEDIN
					&& (link.label().startsWith("Kochi") || link.label().startsWith("Bangalore"));
			if (pinned) {
				assertThat(link.url()).startsWith(before.url() + "&geoId=").endsWith("&distance=50");
			}
			else {
				assertThat(link.url()).as(link.site() + " " + link.label()).isEqualTo(before.url());
			}
		}
		assertThat(QueryParams.of(with.get(1).url())).containsEntry("geoId", List.of("100100512"));
		assertThat(QueryParams.of(with.get(2).url())).containsEntry("geoId", List.of("105214831"));
	}

	@Test
	void theShippedProfilePinsItsFourSeededCitiesOnLinkedInOnly() {
		List<PlannedLink> linkedIn = ChecklistLinkPlanner.plan(TestProfiles.loadShipped())
			.stream()
			.filter(link -> link.site() == SearchSite.LINKEDIN)
			.toList();

		Map<String, String> pinned = Map.of("Kochi", "100100512", "Bangalore", "105214831", "Thiruvananthapuram",
				"109045472", "Hyderabad", "105556991");
		pinned.forEach((place, geoId) -> assertThat(QueryParams.of(linkedIn(linkedIn, place).url())).as(place)
			.containsEntry("location", List.of(place))
			.containsEntry("geoId", List.of(geoId))
			.containsEntry("distance", List.of("50")));
		for (String place : List.of("Kerala", "Mumbai")) {
			assertThat(QueryParams.of(linkedIn(linkedIn, place).url())).as(place)
				.containsEntry("location", List.of(place))
				.doesNotContainKeys("geoId", "distance");
		}
	}

	/** The LinkedIn on-site/hybrid link for {@code place}, found by its label. */
	private static PlannedLink linkedIn(List<PlannedLink> links, String place) {
		return links.stream()
			.filter(link -> link.label().equals(place + " (on-site or hybrid)"))
			.findFirst()
			.orElseThrow(() -> new AssertionError("no LinkedIn link for " + place));
	}

	@Test
	void withoutGeoIdsNoLinkCarriesOne() {
		assertThat(ChecklistLinkPlanner.plan(profile(List.of("Java Developer"), List.of("Kochi", "Kerala"))))
			.allSatisfy(link -> assertThat(QueryParams.of(link.url())).doesNotContainKeys("geoId", "distance"));
	}

	@Test
	void plansPerSiteARemoteLinkThenOneLinkPerOnsiteHybridLocation() {
		List<PlannedLink> links = ChecklistLinkPlanner
			.plan(profile(List.of("Java Developer", "SDE II Java"), List.of("Kochi", "Bangalore", "Kerala")));

		assertThat(links).extracting(PlannedLink::site, PlannedLink::label)
			.containsExactly( //
					tuple(SearchSite.LINKEDIN, "Remote (Worldwide)"),
					tuple(SearchSite.LINKEDIN, "Kochi (on-site or hybrid)"),
					tuple(SearchSite.LINKEDIN, "Bangalore (on-site or hybrid)"),
					tuple(SearchSite.LINKEDIN, "Kerala (on-site or hybrid)"), //
					tuple(SearchSite.NAUKRI, "Remote"), //
					tuple(SearchSite.NAUKRI, "Kochi (on-site or hybrid)"),
					tuple(SearchSite.NAUKRI, "Bangalore (on-site or hybrid)"),
					tuple(SearchSite.NAUKRI, "Kerala (on-site or hybrid)"), //
					tuple(SearchSite.INDEED, "Remote"), //
					tuple(SearchSite.INDEED, "Kochi (any work mode)"),
					tuple(SearchSite.INDEED, "Bangalore (any work mode)"),
					tuple(SearchSite.INDEED, "Kerala (any work mode)"));
	}

	@Test
	void everyLinkOrCombinesAllSearchTerms() {
		List<PlannedLink> links = ChecklistLinkPlanner
			.plan(profile(List.of("Java Developer", "SDE II Java"), List.of("Kochi")));

		assertThat(links).filteredOn(link -> link.site() == SearchSite.LINKEDIN)
			.allSatisfy(link -> assertThat(QueryParams.of(link.url()))
				.containsEntry("keywords", List.of("\"Java Developer\" OR \"SDE II Java\"")));
		assertThat(links).filteredOn(link -> link.site() == SearchSite.NAUKRI)
			.allSatisfy(link -> assertThat(QueryParams.of(link.url()))
				.containsEntry("k", List.of("Java Developer, SDE II Java")));
		assertThat(links).filteredOn(link -> link.site() == SearchSite.INDEED)
			.allSatisfy(link -> assertThat(QueryParams.of(link.url()))
				.containsEntry("q", List.of("\"Java Developer\" OR \"SDE II Java\"")));
	}

}

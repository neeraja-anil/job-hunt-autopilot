package com.jobhunt.sourcing.checklist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class LinkedInSearchUrlBuilderTest {

	private static final List<String> TERMS = List.of("Java Developer", "Spring Boot Developer");

	private final LinkedInSearchUrlBuilder builder = new LinkedInSearchUrlBuilder();

	@Test
	void remoteSearchesWorldwideRemoteRolesFromTheLast24Hours() {
		String url = builder.remote(TERMS);

		assertThat(QueryParams.base(url)).isEqualTo("https://www.linkedin.com/jobs/search/");
		assertThat(QueryParams.of(url)).containsExactly( //
				entry("keywords", List.of("\"Java Developer\" OR \"Spring Boot Developer\"")),
				entry("location", List.of("Worldwide")), //
				entry("f_TPR", List.of("r86400")), //
				entry("f_WT", List.of("2")), //
				entry("sortBy", List.of("DD")));
	}

	@Test
	void onsiteHybridSearchesTheLocationForOnsitePlusHybridRolesFromTheLast24Hours() {
		String url = builder.onsiteHybrid(TERMS, "Kochi");

		Map<String, List<String>> params = QueryParams.of(url);
		assertThat(params).containsEntry("location", List.of("Kochi"))
			.containsEntry("f_TPR", List.of("r86400"))
			.containsEntry("f_WT", List.of("1,3"))
			.containsEntry("keywords", List.of("\"Java Developer\" OR \"Spring Boot Developer\""));
		assertThat(url).contains("&f_WT=1%2C3&").contains("&f_TPR=r86400&").contains("&location=Kochi&");
	}

	private final LinkedInSearchUrlBuilder withGeoIds = new LinkedInSearchUrlBuilder(
			Map.of("Kochi", "100100512", "Bangalore", "105214831"));

	@Test
	void aPlaceWithAGeoIdKeepsEveryParameterAndAddsTheGeoIdAnd50Radius() {
		String url = withGeoIds.onsiteHybrid(TERMS, "Kochi");

		assertThat(QueryParams.base(url)).isEqualTo("https://www.linkedin.com/jobs/search/");
		assertThat(QueryParams.of(url)).containsExactly( //
				entry("keywords", List.of("\"Java Developer\" OR \"Spring Boot Developer\"")),
				entry("location", List.of("Kochi")), //
				entry("f_TPR", List.of("r86400")), //
				entry("f_WT", List.of("1,3")), //
				entry("sortBy", List.of("DD")), //
				entry("geoId", List.of("100100512")), //
				entry("distance", List.of("50")));
		assertThat(url).startsWith(builder.onsiteHybrid(TERMS, "Kochi") + "&")
			.endsWith("&geoId=100100512&distance=50");
		assertThat(QueryParams.of(withGeoIds.onsiteHybrid(TERMS, "Bangalore"))).containsEntry("geoId",
				List.of("105214831"));
	}

	@Test
	void aPlaceWithoutAGeoIdKeepsTheNameOnlyLink() {
		String url = withGeoIds.onsiteHybrid(TERMS, "Mumbai");

		assertThat(url).isEqualTo(builder.onsiteHybrid(TERMS, "Mumbai"));
		assertThat(QueryParams.of(url)).doesNotContainKeys("geoId", "distance");
	}

	@Test
	void aGeoIdIsMatchedOnThePlaceExactlyAsListed() {
		assertThat(withGeoIds.onsiteHybrid(TERMS, "kochi")).isEqualTo(builder.onsiteHybrid(TERMS, "kochi"));
	}

	@Test
	void theRemoteLinkNeverCarriesAGeoId() {
		String url = withGeoIds.remote(TERMS);

		assertThat(url).isEqualTo(builder.remote(TERMS));
		assertThat(QueryParams.of(url)).doesNotContainKeys("geoId", "distance");
	}

	@Test
	void quotesEachTermAndJoinsThemWithOr() {
		assertThat(LinkedInSearchUrlBuilder.keywords(List.of("A", "B C", "D")))
			.isEqualTo("\"A\" OR \"B C\" OR \"D\"");
	}

	@Test
	void percentEncodesSpacesPlusAndAmpersand() {
		String url = builder.onsiteHybrid(List.of("C++ & Java Developer"), "Thiruvananthapuram & Kollam");

		assertThat(url).contains("keywords=%22C%2B%2B%20%26%20Java%20Developer%22")
			.contains("location=Thiruvananthapuram%20%26%20Kollam")
			.doesNotContain(" ")
			.doesNotContain("+");
		assertThat(QueryParams.of(url)).containsEntry("keywords", List.of("\"C++ & Java Developer\""))
			.containsEntry("location", List.of("Thiruvananthapuram & Kollam"));
		assertThat(URI.create(url)).hasHost("www.linkedin.com");
	}

	@Test
	void isTheLinkedInBuilder() {
		assertThat(builder.site()).isEqualTo(SearchSite.LINKEDIN);
	}

}

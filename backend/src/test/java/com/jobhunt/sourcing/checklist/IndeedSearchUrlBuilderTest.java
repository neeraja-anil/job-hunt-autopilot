package com.jobhunt.sourcing.checklist;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

class IndeedSearchUrlBuilderTest {

	private static final List<String> TERMS = List.of("Java Developer", "Spring Boot Developer");

	private final IndeedSearchUrlBuilder builder = new IndeedSearchUrlBuilder();

	@Test
	void remoteSearchesIndeedIndiaRemoteRolesFromTheLast24HoursNewestFirst() {
		String url = builder.remote(TERMS);

		assertThat(QueryParams.base(url)).isEqualTo("https://in.indeed.com/jobs");
		assertThat(QueryParams.of(url)).containsExactly( //
				entry("q", List.of("\"Java Developer\" OR \"Spring Boot Developer\"")), //
				entry("l", List.of("Remote")), //
				entry("fromage", List.of("1")), //
				entry("sort", List.of("date")));
		assertThat(builder.remoteLabel()).isEqualTo("Remote");
	}

	@Test
	void aCityLinkSearchesThatCityInEveryWorkModeAndSaysSo() {
		String url = builder.onsiteHybrid(TERMS, "Kochi");

		assertThat(QueryParams.of(url)).containsEntry("l", List.of("Kochi"))
			.containsEntry("fromage", List.of("1"))
			.containsEntry("sort", List.of("date"))
			.containsEntry("q", List.of("\"Java Developer\" OR \"Spring Boot Developer\""));
		assertThat(builder.locationLabel("Kochi")).isEqualTo("Kochi (any work mode)");
	}

	@Test
	void percentEncodesSpacesPlusAndAmpersand() {
		String url = builder.onsiteHybrid(List.of("C++ & Java Developer"), "Thiruvananthapuram & Kollam");

		assertThat(url).doesNotContain(" ").doesNotContain("+");
		assertThat(QueryParams.of(url)).containsEntry("q", List.of("\"C++ & Java Developer\""))
			.containsEntry("l", List.of("Thiruvananthapuram & Kollam"));
		assertThat(URI.create(url)).hasHost("in.indeed.com");
	}

	@Test
	void isAnAssistedSiteTheAppNeverRequests() {
		assertThat(builder.site()).isEqualTo(SearchSite.INDEED);
	}

}

package com.jobhunt.sourcing.checklist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;

class NaukriSearchUrlBuilderTest {

	private static final List<String> TERMS = List.of("Java Developer", "Spring Boot Developer");

	private final NaukriSearchUrlBuilder builder = new NaukriSearchUrlBuilder();

	@Test
	void remoteSearchesRemoteRolesFromTheLast24HoursWithNoLocation() {
		String url = builder.remote(TERMS);

		assertThat(QueryParams.base(url)).isEqualTo("https://www.naukri.com/java-developer-spring-boot-developer-jobs");
		assertThat(QueryParams.of(url)).containsExactly( //
				entry("k", List.of("Java Developer, Spring Boot Developer")), //
				entry("jobAge", List.of("1")), //
				entry("wfhType", List.of("2")));
		assertThat(QueryParams.of(url)).doesNotContainKey("l");
	}

	@Test
	void onsiteHybridSearchesTheLocationForOfficePlusHybridRolesFromTheLast24Hours() {
		String url = builder.onsiteHybrid(TERMS, "Bangalore");

		assertThat(QueryParams.base(url))
			.isEqualTo("https://www.naukri.com/java-developer-spring-boot-developer-jobs-in-bangalore");
		assertThat(QueryParams.of(url)).containsExactly( //
				entry("k", List.of("Java Developer, Spring Boot Developer")), //
				entry("l", List.of("Bangalore")), //
				entry("jobAge", List.of("1")), //
				entry("wfhType", List.of("0", "3")));
		assertThat(url).endsWith("&jobAge=1&wfhType=0&wfhType=3");
	}

	@Test
	void eachLocationGetsItsOwnPathBecauseNaukriIgnoresAQueryOnlyLocation() {
		assertThat(QueryParams.base(builder.onsiteHybrid(TERMS, "Kochi"))).endsWith("-jobs-in-kochi");
		assertThat(QueryParams.base(builder.onsiteHybrid(TERMS, "Kerala"))).endsWith("-jobs-in-kerala");
	}

	@Test
	void slugsLowerCaseAndHyphenateEveryNonAlphanumericRun() {
		assertThat(NaukriSearchUrlBuilder.slug("Kochi & Kollam")).isEqualTo("kochi-kollam");
		assertThat(NaukriSearchUrlBuilder.slug(List.of("C++ & Java Developer", ".NET", "SDE II")))
			.isEqualTo("c-java-developer-net-sde-ii");
		assertThat(NaukriSearchUrlBuilder.slug(List.of("++", "Java"))).isEqualTo("java");
	}

	@Test
	void commaSeparatesTheTerms() {
		assertThat(NaukriSearchUrlBuilder.keywords(List.of("A", "B C", "D"))).isEqualTo("A, B C, D");
	}

	@Test
	void percentEncodesSpacesPlusAndAmpersand() {
		String url = builder.onsiteHybrid(List.of("C++ & Java Developer", "SDE II"), "Kochi & Kollam");

		assertThat(url).contains("k=C%2B%2B%20%26%20Java%20Developer%2C%20SDE%20II")
			.contains("l=Kochi%20%26%20Kollam")
			.doesNotContain(" ")
			.doesNotContain("+");
		assertThat(QueryParams.of(url)).containsEntry("k", List.of("C++ & Java Developer, SDE II"))
			.containsEntry("l", List.of("Kochi & Kollam"));
		assertThat(URI.create(url)).hasHost("www.naukri.com").hasPath("/c-java-developer-sde-ii-jobs-in-kochi-kollam");
	}

	@Test
	void isTheNaukriBuilder() {
		assertThat(builder.site()).isEqualTo(SearchSite.NAUKRI);
	}

}

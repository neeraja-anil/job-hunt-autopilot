package com.jobhunt.contacts.query;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import com.jobhunt.contacts.PeopleSearchLink;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The LinkedIn People searches: built from the company name, never fetched (AD-9). */
class PeopleSearchLinksTest {

	@Test
	void twoPeopleSearchesWithTheCompanyNameAndTheirTerms() {
		List<PeopleSearchLink> links = PeopleSearchLinks.forCompany("Simelabs");

		assertThat(links).extracting(PeopleSearchLink::label)
			.containsExactly("Recruiters and HR", "Hiring and engineering managers");
		assertThat(links).extracting(link -> keywords(link.url()))
			.containsExactly("\"Simelabs\" (recruiter OR \"talent acquisition\" OR HR)",
					"\"Simelabs\" (\"engineering manager\" OR \"hiring manager\" OR \"tech lead\")");
		assertThat(links.getFirst().url()).isEqualTo("https://www.linkedin.com/search/results/people/?keywords="
				+ "%22Simelabs%22%20%28recruiter%20OR%20%22talent%20acquisition%22%20OR%20HR%29");
	}

	@Test
	void theUrlIsOnLinkedInPeopleSearchWithOnlyTheKeywordsParameter() {
		for (PeopleSearchLink link : PeopleSearchLinks.forCompany("Nuvento Pvt. Ltd & Co")) {
			URI uri = URI.create(link.url());
			assertThat(uri.getScheme()).isEqualTo("https");
			assertThat(uri.getHost()).isEqualTo("www.linkedin.com");
			assertThat(uri.getPath()).isEqualTo("/search/results/people/");
			assertThat(uri.getRawQuery()).startsWith("keywords=").doesNotContain("&").doesNotContain("+");
			assertThat(keywords(link.url())).startsWith("\"Nuvento\" (");
		}
	}

	@Test
	void whitespaceInTheNameIsCollapsed() {
		assertThat(keywords(PeopleSearchLinks.forCompany("  Acme \n Labs ").getFirst().url()))
			.startsWith("\"Acme Labs\" (recruiter");
	}

	@Test
	void theReferralSearchesAreTheNetworkAndTheEngineersAtTheCompanyWithItsLegalFormLeftOut() {
		List<PeopleSearchLink> links = PeopleSearchLinks.referralsAt("ThoughtMinds System Pvt Ltd");

		assertThat(links).extracting(PeopleSearchLink::label).containsExactly("People you know there", "Engineers there");
		assertThat(links).extracting(link -> keywords(link.url()))
			.containsExactly("\"ThoughtMinds System\"",
					"\"ThoughtMinds System\" (\"software engineer\" OR developer OR backend OR \"full stack\")");
		URI network = URI.create(links.getFirst().url());
		assertThat(network.getHost()).isEqualTo("www.linkedin.com");
		assertThat(network.getPath()).isEqualTo("/search/results/people/");
		assertThat(network.getRawQuery()).as("network is URL-encoded JSON")
			.isEqualTo("keywords=%22ThoughtMinds%20System%22&network=%5B%22F%22%2C%22S%22%5D");
		assertThat(URLDecoder.decode(network.getRawQuery().split("&network=")[1], StandardCharsets.UTF_8))
			.isEqualTo("[\"F\",\"S\"]");
		assertThat(URI.create(links.get(1).url()).getRawQuery()).startsWith("keywords=").doesNotContain("&")
			.doesNotContain("+");
	}

	@Test
	void noReferralSearchesForABlankCompany() {
		assertThat(PeopleSearchLinks.referralsAt("  ")).isEmpty();
		assertThat(PeopleSearchLinks.referralsAt(null)).isEmpty();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			Simelabs Private Limited     | Simelabs
			Nuvento Pvt. Ltd.            | Nuvento
			Nuvento Pvt Ltd              | Nuvento
			Acme Technologies Pvt. Ltd   | Acme Technologies
			Acme & Co                    | Acme
			Acme Co.                     | Acme
			Acme, Inc.                   | Acme
			Zoho LLP                     | Zoho
			Limited Brands Ltd           | Limited Brands
			Ltd                          | Ltd
			Coco Labs                    | Coco Labs
			Say "Hi" Ltd                 | Say Hi
			""")
	void theLegalFormIsLeftOut(String company, String name) {
		assertThat(PeopleSearchLinks.searchName(company)).isEqualTo(name);
	}

	@Test
	void aBlankCompanyHasNoLinks() {
		assertThat(PeopleSearchLinks.forCompany("  ")).isEmpty();
		assertThat(PeopleSearchLinks.forCompany(null)).isEmpty();
	}

	private static String keywords(String url) {
		String query = URI.create(url).getRawQuery().split("&")[0];
		return URLDecoder.decode(query.substring("keywords=".length()), StandardCharsets.UTF_8);
	}

}

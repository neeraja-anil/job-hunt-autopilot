package com.jobhunt.platform.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AssistedSiteDenylistTest {

	@ParameterizedTest
	@ValueSource(strings = { "linkedin.com", "www.linkedin.com", "in.linkedin.com", "LinkedIn.COM", "linkedin.com.",
			"lnkd.in", "media.licdn.com", "naukri.com", "www.naukri.com", "indeed.com", "in.indeed.com",
			"uk.indeed.co.uk", "indeed.de", "de.indeed.com", "wellfound.com", "cutshort.io", "www.instahyre.com",
			"foundit.in", "www.foundit.in", "hirist.tech", "technopark.in", "www.technopark.in" })
	void blocksAssistedOnlyDomainsAndSubdomains(String host) {
		assertThat(AssistedSiteDenylist.isAssisted(host)).as(host).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "api.himalayas.app", "himalayas.app", "notlinkedin.com", "linkedin.com.evil.io",
			"mylinkedin.com", "notindeed.com", "indeedjobs.com", "indeed.example.com", "indeed.com.evil.io",
			"boards.greenhouse.io", "jobs.lever.co", "jobs.ashbyhq.com", "apply.workable.com", "jobicy.com",
			"infopark.in", "localhost", "127.0.0.1", "[::1]", "" })
	void allowsOtherHostsIncludingLookAlikes(String host) {
		assertThat(AssistedSiteDenylist.isAssisted(host)).as(host).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://www.linkedin.com/jobs/view/123", "https://in.linkedin.com/jobs/view/1",
			"https://lnkd.in/abc", "https://www.naukri.com/job-listings-x", "https://in.indeed.com/viewjob?jk=1",
			"https://uk.indeed.co.uk/viewjob", "https://indeed.de/job", "https://wellfound.com/jobs/1" })
	void namesTheAssistedSiteOfAUrl(String url) {
		String expected = url.contains("linkedin") || url.contains("lnkd") ? "LinkedIn"
				: url.contains("naukri") ? "Naukri" : url.contains("indeed") ? "Indeed" : "Wellfound";
		assertThat(AssistedSiteDenylist.siteName(URI.create(url))).as(url).hasValue(expected);
	}

	@Test
	void everyListedDomainHasASiteName() {
		for (String domain : AssistedSiteDenylist.DOMAINS) {
			assertThat(AssistedSiteDenylist.siteName(domain)).as(domain).isPresent().get().isNotEqualTo(domain);
			assertThat(AssistedSiteDenylist.siteName(URI.create("https://www." + domain + "/x"))).as(domain)
				.isEqualTo(AssistedSiteDenylist.siteName(domain));
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://boards.greenhouse.io/acme/jobs/1", "https://notlinkedin.com/jobs",
			"https://indeed.example.com/x", "https://linkedin.com.evil.io/x", "mailto:hr@linkedin.com" })
	void namesNoSiteForOtherUrls(String url) {
		assertThat(AssistedSiteDenylist.siteName(URI.create(url))).as(url).isEmpty();
	}

	@Test
	void checksTheHostOfAUrlNotItsUserInfoOrPath() {
		assertThat(AssistedSiteDenylist.isAssisted(URI.create("https://himalayas.app@www.linkedin.com/jobs"))).isTrue();
		assertThat(AssistedSiteDenylist.isAssisted(URI.create("https://api.himalayas.app/linkedin.com"))).isFalse();
		assertThat(AssistedSiteDenylist.isAssisted(URI.create("https://api.himalayas.app/?next=https://lnkd.in/x")))
			.isFalse();
	}

	@Test
	void requireAllowedNamesTheBlockedHost() {
		assertThatThrownBy(() -> AssistedSiteDenylist.requireAllowed(URI.create("https://in.linkedin.com/jobs")))
			.isInstanceOfSatisfying(AssistedSiteBlockedException.class,
					ex -> assertThat(ex.host()).isEqualTo("in.linkedin.com"))
			.hasMessageContaining("in.linkedin.com");
		assertThatCode(() -> AssistedSiteDenylist.requireAllowed(URI.create("https://api.himalayas.app/jobs/api")))
			.doesNotThrowAnyException();
	}

}

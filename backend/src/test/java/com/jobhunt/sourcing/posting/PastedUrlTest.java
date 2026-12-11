package com.jobhunt.sourcing.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobhunt.sourcing.PastedPostingRejectedException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PastedUrlTest {

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { //
			"https://www.linkedin.com/jobs/view/123?trk=x|https://www.linkedin.com/jobs/view/123", //
			"https://www.linkedin.com/jobs/view/123/?refId=a&trackingId=b%3D%3D|https://www.linkedin.com/jobs/view/123", //
			"HTTPS://WWW.LinkedIn.COM/jobs/view/123|https://www.linkedin.com/jobs/view/123", //
			"https://example.com/jobs/Java-Dev#apply|https://example.com/jobs/Java-Dev", //
			"https://example.com/jobs?id=7&utm_source=x&utm_Medium=y&src=feed|https://example.com/jobs?id=7", //
			"https://example.com/jobs?UTM_CAMPAIGN=z&id=7&page=2|https://example.com/jobs?id=7&page=2", //
			"https://example.com:443/jobs/1|https://example.com/jobs/1", //
			"http://example.com:80/jobs/1|http://example.com/jobs/1", //
			"https://example.com:8443/jobs/1|https://example.com:8443/jobs/1", //
			"https://example.com/|https://example.com", //
			"https://example.com|https://example.com", //
			"https://example.com/jobs//|https://example.com/jobs", //
			"https://example.com/jobs?|https://example.com/jobs", //
			"https://example.com/jobs?trk=a&&id=1|https://example.com/jobs?id=1" })
	void normalizesCaseFragmentTrailingSlashAndTrackingParameters(String url, String normalized) {
		assertThat(PastedUrl.normalized(PastedUrl.checked(url))).isEqualTo(normalized);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { //
			"https://www.linkedin.com/jobs/view/java-backend-developer-at-acme-4012345678|4012345678", //
			"https://in.linkedin.com/jobs/view/java-backend-developer-at-acme-4012345678/?trk=x|4012345678", //
			"https://www.linkedin.com/jobs/view/4012345678|4012345678", //
			"https://www.linkedin.com/comm/jobs/view/4012345678/?trackingId=abc%3D%3D&refId=x|4012345678", //
			"https://linkedin.com/jobs/view/4012345678/|4012345678", //
			"https://www.linkedin.com/jobs/search/?currentJobId=4012345678&keywords=java|4012345678", //
			"https://www.linkedin.com/jobs/collections/recommended/?currentJobId=4012345678|4012345678" })
	void aLinkedInJobHasOneIdentityWhateverPageItWasCopiedFrom(String url, String jobId) {
		assertThat(PastedUrl.normalized(PastedUrl.checked(url)))
			.isEqualTo("https://www.linkedin.com/jobs/view/" + jobId);
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://in.indeed.com/viewjob?jk=abc123def&from=serp", "https://in.indeed.com/jobs?q=java&vjk=x&jk=abc123def",
			"https://www.indeed.com/rc/clk?jk=abc123def&fccid=1", "https://uk.indeed.co.uk/viewjob?jk=abc123def" })
	void anIndeedJobHasOneIdentityWhateverPageItWasCopiedFrom(String url) {
		assertThat(PastedUrl.normalized(PastedUrl.checked(url))).isEqualTo("https://in.indeed.com/viewjob?jk=abc123def");
	}

	@Test
	void aNaukriListingIsItsLinkWithoutTheQuery() {
		assertThat(PastedUrl.normalized(PastedUrl.checked(
				"https://www.naukri.com/job-listings-java-developer-acme-kochi-2-to-5-years-091124012345?src=jobsearchDesk&xp=1&xid=2&uid=3")))
			.isEqualTo("https://www.naukri.com/job-listings-java-developer-acme-kochi-2-to-5-years-091124012345");
	}

	@Test
	void otherLinkedInPagesAndLookAlikesAreNotCanonicalized() {
		assertThat(PastedUrl.normalized("https://www.linkedin.com/company/acme/jobs"))
			.isEqualTo("https://www.linkedin.com/company/acme/jobs");
		assertThat(PastedUrl.normalized("https://notlinkedin.com/jobs/view/123"))
			.isEqualTo("https://notlinkedin.com/jobs/view/123");
		assertThat(PastedUrl.normalized("https://example.com/viewjob?jk=1")).isEqualTo("https://example.com/viewjob?jk=1");
	}

	@ParameterizedTest
	@CsvSource(delimiter = ' ', value = { //
			"https://jobs.exämple.de/stelle/1 https://jobs.xn--exmple-cua.de/stelle/1", //
			"https://careers_portal.example.com/jobs/1 https://careers_portal.example.com/jobs/1", //
			"https://example.com/jobs?q=java|spring&x={1} https://example.com/jobs?q=java%7Cspring&x=%7B1%7D", //
			"https://example.com/jobs/développeur?ville=Kochi#détails https://example.com/jobs/d%C3%A9veloppeur?ville=Kochi#d%C3%A9tails", //
			"https://example.com/jobs/50%25-remote https://example.com/jobs/50%25-remote", //
			"https://example.com/jobs/100% https://example.com/jobs/100%25" })
	void browserCopiedUrlsAreEncodedNotRefused(String url, String stored) {
		assertThat(PastedUrl.checked(url)).isEqualTo(stored);
		assertThat(PastedUrl.checked(stored)).as("encoding is idempotent").isEqualTo(stored);
	}

	@Test
	void spacesAreEncoded() {
		assertThat(PastedUrl.checked("https://example.com/jobs/Java Developer?q=a b"))
			.isEqualTo("https://example.com/jobs/Java%20Developer?q=a%20b");
	}

	@Test
	void anEncodedAndAnUnencodedCopyAreOneIdentity() {
		assertThat(PastedUrl.normalized(PastedUrl.checked("https://Exämple.de/jobs/Java Developer/")))
			.isEqualTo(PastedUrl.normalized(PastedUrl.checked("https://xn--exmple-cua.de/jobs/Java%20Developer")));
	}

	@Test
	void theSameJobCopiedFromTwoPagesIsOneIdentity() {
		String fromSearch = PastedUrl.normalized(
				"https://www.linkedin.com/jobs/view/4012345678/?trackingId=abc&refId=xyz&trk=public_jobs_topcard");
		String fromAlert = PastedUrl.normalized("https://www.linkedin.com/jobs/view/4012345678?utm_source=alert");
		assertThat(fromSearch).isEqualTo(fromAlert);
		assertThat(PostingIntakeService.sha256(fromSearch)).isEqualTo(PostingIntakeService.sha256(fromAlert))
			.hasSize(64)
			.matches("[0-9a-f]{64}");
	}

	@Test
	void keepsTheUrlAsGivenOnlyStripped() {
		assertThat(PastedUrl.checked("  https://www.linkedin.com/jobs/view/123?trk=x \n"))
			.isEqualTo("https://www.linkedin.com/jobs/view/123?trk=x");
		assertThat(PastedUrl.checked(null)).isNull();
		assertThat(PastedUrl.checked("   ")).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = { "ftp://x", "javascript:alert(1)", "mailto:hr@example.com", "example.com/jobs/1",
			"www.linkedin.com/jobs/view/1", "https:///jobs", "https://exa mple.com/", "data:text/html,hi", "file:///etc/passwd", "https://example.com:99999/",
			"https://example.com:http/", "https://exa|mple.com/" })
	void refusesAnythingButAnHttpUrlWithAHost(String url) {
		assertThatThrownBy(() -> PastedUrl.checked(url)).isInstanceOf(PastedPostingRejectedException.class);
	}

	@Test
	void refusesAUrlOver2000Characters() {
		String longest = "https://example.com/" + "a".repeat(2000 - "https://example.com/".length());
		assertThat(PastedUrl.checked(longest)).hasSize(2000);
		assertThatThrownBy(() -> PastedUrl.checked(longest + "a")).isInstanceOf(PastedPostingRejectedException.class)
			.hasMessageContaining("2000");
	}

	@Test
	void namesTheAssistedSiteWithoutAnyRequest() {
		assertThat(PastedUrl.siteName("https://www.linkedin.com/jobs/view/123")).hasValue("LinkedIn");
		assertThat(PastedUrl.siteName("https://www.naukri.com/job-listings-java-123")).hasValue("Naukri");
		assertThat(PastedUrl.siteName("https://in.indeed.com/viewjob?jk=1")).hasValue("Indeed");
		assertThat(PastedUrl.siteName("https://boards.greenhouse.io/acme/jobs/1")).isEmpty();
		assertThat(PastedUrl.siteName("not a url")).isEmpty();
	}

}

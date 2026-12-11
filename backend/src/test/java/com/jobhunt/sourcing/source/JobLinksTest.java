package com.jobhunt.sourcing.source;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JobLinksTest {

	@ParameterizedTest
	@ValueSource(strings = { "https://www.linkedin.com/comm/jobs/view/4012345678/?trackingId=abc%3D%3D&refId=x",
			"https://www.linkedin.com/jobs/view/4012345678", "https://in.linkedin.com/jobs/view/java-developer-at-acme-4012345678/",
			"https://www.linkedin.com/comm/jobs/view/4012345678?trk=eml", "https://www.linkedin.com/jobs/search/?currentJobId=4012345678&geoId=1",
			"HTTPS://WWW.LINKEDIN.COM/comm/jobs/view/4012345678/" })
	void aLinkedInJobLinkIsTheJobsOneUrl(String link) {
		assertThat(JobLinks.linkedIn(link)).contains(new JobLinks.Job("4012345678",
				"https://www.linkedin.com/jobs/view/4012345678"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://www.linkedin.com/comm/jobs/search-results/?keywords=java",
			"https://www.linkedin.com/comm/jobs/alerts?x=1", "https://notlinkedin.com/jobs/view/4012345678",
			"https://www.linkedin.com.evil.example/jobs/view/4012345678", "mailto:jobs@linkedin.com", "" })
	void otherLinksAreNoLinkedInJob(String link) {
		assertThat(JobLinks.linkedIn(link)).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://in.indeed.com/rc/clk/dl?jk=5c0f1e2d3b4a6978&from=ja&tk=x",
			"https://www.indeed.com/viewjob?from=ja&jk=5c0f1e2d3b4a6978", "https://indeed.co.in/pagead?jk=5c0f1e2d3b4a6978" })
	void anIndeedLinkWithJkIsTheJobsOneUrl(String link) {
		assertThat(JobLinks.indeed(link)).contains(new JobLinks.Job("5c0f1e2d3b4a6978",
				"https://in.indeed.com/viewjob?jk=5c0f1e2d3b4a6978"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://in.indeed.com/jobs?q=java", "https://example.com/viewjob?jk=5c0f1e2d3b4a6978",
			"https://in.indeed.com/viewjob?jk=" })
	void otherLinksAreNoIndeedJob(String link) {
		assertThat(JobLinks.indeed(link)).isEmpty();
	}

	@Test
	void aNaukriListingIsItsTrailingIdAndTheLinkWithoutItsQuery() {
		assertThat(JobLinks.naukri("https://www.naukri.com/job-listings-java-developer-acme-kochi-2-to-5-years-091124012345?src=jobsearchDesk&xp=1"))
			.contains(new JobLinks.Job("091124012345",
					"https://www.naukri.com/job-listings-java-developer-acme-kochi-2-to-5-years-091124012345"));
		assertThat(JobLinks.naukri("https://www.naukri.com/jd/job-listings-software-developer-experion-kochi-4-to-9-years-181126017324?xp=4#top"))
			.contains(new JobLinks.Job("181126017324",
					"https://www.naukri.com/jd/job-listings-software-developer-experion-kochi-4-to-9-years-181126017324"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://www.naukri.com/mnjuser/recommendedjobs?x=1", "https://tr.naukri.com?data=x&redirect=y",
			"https://example.com/job-listings-java-091124012345", "https://www.naukri.com/job-listings-no-id" })
	void otherLinksAreNoNaukriJob(String link) {
		assertThat(JobLinks.naukri(link)).isEmpty();
	}

}

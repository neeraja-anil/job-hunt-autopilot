package com.jobhunt.sourcing.source.alerts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.sourcing.source.Fixtures;
import org.junit.jupiter.api.Test;

/**
 * The per-site parsers on sanitized copies of real alerts (LinkedIn, Naukri; 2026-11) and a synthetic Indeed alert.
 * The fixtures' links keep their shape, with every query value replaced by {@code REDACTED}.
 */
class AlertParsersTest {

	private final LinkedInAlertParser linkedIn = new LinkedInAlertParser();

	private final NaukriAlertParser naukri = new NaukriAlertParser();

	private final IndeedAlertParser indeed = new IndeedAlertParser();

	@Test
	void aLinkedInDigestGivesEachJobWithItsCanonicalUrlAndTheCompanyAndLocationLine() {
		ParsedAlert parsed = linkedIn.parse(Fixtures.read("alerts/linkedin-backend-bengaluru.html"),
				Fixtures.read("alerts/linkedin-backend-bengaluru.txt"));

		assertThat(parsed.skipped()).isZero();
		assertThat(parsed.jobs()).extracting(AlertJob::externalId, AlertJob::url, AlertJob::title, AlertJob::company,
				AlertJob::location)
			.containsExactly(
					tuple("4491848591", "https://www.linkedin.com/jobs/view/4491848591",
							"Backend Developer (Spring Boot & Microservices architecture)", "Zilo AI",
							"Greater Bengaluru Area (On-site)"),
					tuple("4493202067", "https://www.linkedin.com/jobs/view/4493202067", "Software Engineer -II",
							"Socure", "Bengaluru (On-site)"),
					tuple("4484837630", "https://www.linkedin.com/jobs/view/4484837630",
							"Fullstack Java With React-Software Engineer III", "Deloitte", "Bengaluru"),
					tuple("4458959260", "https://www.linkedin.com/jobs/view/4458959260", "Software Engineer",
							"Ericsson", "Bengaluru"),
					tuple("4468273121", "https://www.linkedin.com/jobs/view/4468273121",
							"Software Development Engineer II, India HealthCare", "Amazon", "Bengaluru"),
					tuple("4477826957", "https://www.linkedin.com/jobs/view/4477826957",
							"Software Development Engineer, AWS DynamoDB", "Amazon Web Services (AWS)", "Bengaluru"));
	}

	@Test
	void linkedInHybridLocationsAreKeptAsShown() {
		ParsedAlert parsed = linkedIn.parse(Fixtures.read("alerts/linkedin-java-bengaluru.html"), null);

		assertThat(parsed.jobs()).hasSize(6);
		assertThat(parsed.jobs()).extracting(AlertJob::company, AlertJob::location)
			.contains(tuple("GE HealthCare", "Bengaluru (Hybrid)"),
					tuple("Thermo Fisher Scientific", "Bengaluru East (Hybrid)"),
					tuple("Disney Experiences", "Bengaluru East"));
		assertThat(linkedIn.parse(Fixtures.read("alerts/linkedin-java-bengaluru-2.html"), null).jobs())
			.extracting(AlertJob::externalId)
			.containsExactly("4492918236", "4492910823", "4491931356", "4492558313", "4492575414", "4491798535");
		assertThat(linkedIn.parse(Fixtures.read("alerts/linkedin-software-engineer.html"), null).jobs())
			.extracting(AlertJob::externalId, AlertJob::title, AlertJob::company)
			.contains(tuple("4493256703", "MBD", "Capgemini"), tuple("4493279255", "MBD", "Capgemini Engineering"));
	}

	@Test
	void withoutHtmlTheLinkedInPlainTextIsRead() {
		ParsedAlert parsed = linkedIn.parse(null, Fixtures.read("alerts/linkedin-software-engineer.txt"));

		assertThat(parsed.skipped()).isZero();
		assertThat(parsed.jobs()).extracting(AlertJob::externalId, AlertJob::title, AlertJob::company,
				AlertJob::location)
			.containsExactly(tuple("4493232323", "Software Engineer", "Capgemini", "Bengaluru"),
					tuple("4493202067", "Software Engineer -II", "Socure", "Bengaluru"),
					tuple("4458959260", "Software Engineer", "Ericsson", "Bengaluru"),
					tuple("4493256703", "MBD", "Capgemini", "Bengaluru"),
					tuple("4468273121", "Software Development Engineer II, India HealthCare", "Amazon", "Bengaluru"),
					tuple("4493279255", "MBD", "Capgemini Engineering", "Bengaluru"));
	}

	@Test
	void whenNoHtmlCardIsReadableThePlainTextIsRead() {
		String unreadable = """
				<table><tr><td><a href="https://www.linkedin.com/comm/jobs/view/4493232323/?trackingId=x">Software Engineer</a>
				</td></tr></table>""";

		ParsedAlert parsed = linkedIn.parse(unreadable, Fixtures.read("alerts/linkedin-software-engineer.txt"));

		assertThat(parsed.skipped()).isZero();
		assertThat(parsed.jobs()).extracting(AlertJob::externalId)
			.containsExactly("4493232323", "4493202067", "4458959260", "4493256703", "4468273121", "4493279255");
		assertThat(linkedIn.parse(unreadable, "no jobs here").skipped()).as("no job in the text either: the HTML's result")
			.isEqualTo(1);
	}

	@Test
	void aNaukriAlertGivesEachListingWithItsTrailingIdAndLocation() {
		ParsedAlert parsed = naukri.parse(Fixtures.read("alerts/naukri-recommended.html"), null);

		assertThat(parsed.skipped()).isZero();
		assertThat(parsed.jobs()).hasSize(15);
		assertThat(parsed.jobs()).extracting(AlertJob::externalId, AlertJob::url, AlertJob::title, AlertJob::company,
				AlertJob::location)
			.contains(
					tuple("181126017324",
							"https://www.naukri.com/jd/job-listings-software-developer-experion-kochi-thiruvananthapuram-4-to-9-years-181126017324",
							"Software Developer", "Experion", "Hybrid - Kochi, T..."),
					tuple("161126021989",
							"https://www.naukri.com/jd/job-listings-software-developer-bahwan-cybertek-hyderabad-4-to-7-years-161126021989",
							"Software Developer", "Bahwan CyberTek", "Hyderabad"),
					tuple("211026016239",
							"https://www.naukri.com/jd/job-listings-java-developer-kotak-mahindra-bank-hyderabad-bengaluru-3-to-7-years-211026016239",
							"Java Developer", "Kotak Mahindra Bank", "Hyderabad, Bengaluru"));
		assertThat(parsed.jobs()).allSatisfy(job -> assertThat(job.url()).doesNotContain("?"));
	}

	@Test
	void aNaukriAlertReachingItsJobOnlyThroughATrackingRedirectHasNoJob() {
		ParsedAlert parsed = naukri.parse(Fixtures.read("alerts/naukri-neo-early-alert.html"), null);

		assertThat(parsed.jobs()).isEmpty();
		assertThat(parsed.skipped()).isZero();
	}

	@Test
	void aSyntheticIndeedAlertGivesEachJkJobInBothLayouts() {
		ParsedAlert parsed = indeed.parse(Fixtures.read("alerts/indeed-synthetic.html"), null);

		assertThat(parsed.skipped()).isZero();
		assertThat(parsed.jobs()).extracting(AlertJob::externalId, AlertJob::url, AlertJob::title, AlertJob::company,
				AlertJob::location)
			.containsExactly(
					tuple("5c0f1e2d3b4a6978", "https://in.indeed.com/viewjob?jk=5c0f1e2d3b4a6978",
							"Java Backend Developer", "Acme Labs", "Kochi, Kerala"),
					tuple("9a8b7c6d5e4f3a21", "https://in.indeed.com/viewjob?jk=9a8b7c6d5e4f3a21",
							"Software Engineer - Java", "Nimbus Systems", "Remote"),
					tuple("1f2e3d4c5b6a7980", "https://in.indeed.com/viewjob?jk=1f2e3d4c5b6a7980",
							"Java Full Stack Developer", "Harbor Tech", "Hybrid remote in Bengaluru, Karnataka"));
	}

	@Test
	void aJobLinkWithNoReadableFieldsIsSkipped() {
		String html = """
				<table><tr><td><a href="https://www.linkedin.com/comm/jobs/view/111/?trackingId=x">Java Developer</a>
				</td></tr></table>
				<table><tr><td><a href="https://www.linkedin.com/comm/jobs/view/222/?trackingId=x">Java Engineer</a>
				<p>Acme Labs · Kochi, Kerala (Hybrid)</p></td></tr></table>""";

		ParsedAlert parsed = linkedIn.parse(html, null);

		assertThat(parsed.jobs()).extracting(AlertJob::externalId, AlertJob::company, AlertJob::location)
			.containsExactly(tuple("222", "Acme Labs", "Kochi, Kerala (Hybrid)"));
		assertThat(parsed.skipped()).isEqualTo(1);
	}

	@Test
	void anEmailWithNoJobLinkHasNoJob() {
		assertThat(linkedIn.parse("<p>Your weekly digest</p><a href=\"https://www.linkedin.com/feed\">Feed</a>", "")
			.jobs()).isEmpty();
		assertThat(naukri.parse(null, "text only")).isEqualTo(ParsedAlert.NONE);
		assertThat(indeed.parse("", null)).isEqualTo(ParsedAlert.NONE);
	}

	@Test
	void workModeIsHybridOrRemoteOnlyWhenTheLocationSaysSo() {
		assertThat(AlertJobSource.workMode("Bengaluru (Hybrid)")).isEqualTo(WorkMode.HYBRID);
		assertThat(AlertJobSource.workMode("Hybrid - Kochi, T...")).isEqualTo(WorkMode.HYBRID);
		assertThat(AlertJobSource.workMode("Hybrid remote in Bengaluru, Karnataka")).isEqualTo(WorkMode.HYBRID);
		assertThat(AlertJobSource.workMode("India (Remote)")).isEqualTo(WorkMode.REMOTE);
		assertThat(AlertJobSource.workMode("Bengaluru (On-site)")).isEqualTo(WorkMode.UNKNOWN);
		assertThat(AlertJobSource.workMode("Remoteville")).isEqualTo(WorkMode.UNKNOWN);
	}

}

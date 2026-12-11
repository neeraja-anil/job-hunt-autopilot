package com.jobhunt.sourcing.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.jobhunt.platform.http.FakeOutboundHttp;
import com.jobhunt.platform.http.OutboundHttp;
import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.WorkMode;
import org.junit.jupiter.api.Test;

/** Saved Himalayas responses only: no request leaves the JVM. */
class HimalayasJobSourceTest {

	/** 2026-11-03 13:30 IST: the paging cut-off (run start - 48h) is 2026-11-01T08:00Z. */
	private static final Instant RUN_START = Instant.parse("2026-11-03T08:00:00Z");

	private static final String TERM = "Java Developer";

	private static final String INDIA = "https://himalayas.app/jobs/api/search?q=Java%20Developer&country=IN&sort=recent&page=";

	private static final String WORLDWIDE = "https://himalayas.app/jobs/api/search?q=Java%20Developer&worldwide=true&sort=recent&page=";

	private final FakeOutboundHttp http = new FakeOutboundHttp();

	private final List<Map<String, String>> sentHeaders = new ArrayList<>();

	private final OutboundHttp recording = (uri, headers) -> {
		sentHeaders.add(headers);
		return http.get(uri, headers);
	};

	@Test
	void mapsEveryFieldOfALiveJob() {
		serveLiveCapture();

		FetchBatch batch = source("").fetch(context());

		NormalizedPosting twilio = posting(batch, "https://himalayas.app/companies/twilio/jobs/software-engineer-l3-333774507");
		assertThat(twilio.sourceName()).isEqualTo("himalayas");
		assertThat(twilio.url()).isEqualTo(twilio.externalId());
		assertThat(twilio.applyUrl()).isEqualTo(
				"https://himalayas.app/companies/twilio/jobs/software-engineer-l3-333774507?utm_source=api");
		assertThat(twilio.company()).isEqualTo("Twilio");
		assertThat(twilio.title()).isEqualTo("Software Engineer (L3)");
		assertThat(twilio.workMode()).isEqualTo(WorkMode.REMOTE);
		assertThat(twilio.location()).isEqualTo("Remote");
		assertThat(twilio.locationRestrictions()).containsExactly("India");
		assertThat(twilio.postedAt()).isEqualTo(Instant.parse("2026-11-02T22:50:05Z"));
		assertThat(twilio.dateSemantic()).as("pubDate is the last-updated time").isEqualTo(DateSemantic.UPDATED);
		assertThat(twilio.description()).startsWith("See yourself at Twilio\n\nJoin the team as our next Senior")
			.doesNotContain("<", "href");
		assertThat(twilio.salaryText()).isNull();

		assertThat(posting(batch, "https://himalayas.app/companies/miratech/jobs/junior-project-coordinator-1347393549")
			.locationRestrictions()).containsExactly("India", "Ukraine");
	}

	@Test
	void buildsSalaryTextFromMinMaxCurrencyAndPeriod() {
		serveLiveCapture();

		FetchBatch batch = source("").fetch(context());

		assertThat(batch.postings()).filteredOn(p -> p.company().equals("Coinbase"))
			.singleElement()
			.extracting(NormalizedPosting::salaryText)
			.isEqualTo("INR 6,612,000–6,612,600 per year");
		assertThat(batch.postings()).filteredOn(p -> p.company().equals("vCluster Labs"))
			.singleElement()
			.extracting(NormalizedPosting::salaryText)
			.isEqualTo("EUR 60,000–125,000 per year");
		assertThat(batch.postings()).filteredOn(p -> p.company().equals("Alien Intellect"))
			.singleElement()
			.extracting(NormalizedPosting::salaryText)
			.isEqualTo("USD 2,000–3,000 per month");
	}

	@Test
	void stopsAtThePageWhoseEveryPubDateIsOlderThan48hAndOnAnEmptyPage() {
		serveLiveCapture();

		FetchBatch batch = source("").fetch(context());

		// India page 2 is all older than the cut-off, so page 3 is never asked for. Worldwide page 1 has a recent
		// job, so page 2 is asked for, and it is empty.
		assertThat(http.requested()).containsExactly(URI.create(INDIA + 1), URI.create(INDIA + 2),
				URI.create(WORLDWIDE + 1), URI.create(WORLDWIDE + 2));
		assertThat(batch.postings()).as("the old page's jobs are still mapped").anyMatch(p -> p.company().equals("Coinbase"));
	}

	@Test
	void stopsOnThePageThatReachesTotalCount() {
		http.respond(INDIA + 1, 200, Fixtures.read("himalayas/empty.json"));
		http.respond(WORLDWIDE + 1, 200, Fixtures.read("himalayas/search-worldwide-last-page.json"));

		FetchBatch batch = source("").fetch(context());

		assertThat(http.requested()).as("no request for the empty page after the last one")
			.containsExactly(URI.create(INDIA + 1), URI.create(WORLDWIDE + 1));
		assertThat(batch.postings()).hasSize(4);
	}

	@Test
	void aPageShorterThanTheLimitIsNotTheLastOne() {
		// The live page 1 held 19 jobs with limit 20, out of 573: a short page says nothing about the end.
		serveLiveCapture();

		source("").fetch(context());

		assertThat(http.requested()).contains(URI.create(INDIA + 2));
	}

	@Test
	void spacesRequestsApart() {
		serveLiveCapture();
		long started = System.nanoTime();

		new HimalayasJobSource(recording, "", Duration.ofMillis(100)).fetch(context());

		assertThat(http.requested()).hasSize(4);
		assertThat(Duration.ofNanos(System.nanoTime() - started)).as("three gaps between four requests")
			.isGreaterThanOrEqualTo(Duration.ofMillis(300));
	}

	@Test
	void stopsAfterFivePages() {
		for (int page = 1; page <= 6; page++) {
			http.respond(INDIA + page, 200, Fixtures.read("himalayas/search-page1.json"));
		}
		http.respond(WORLDWIDE + 1, 200, Fixtures.read("himalayas/empty.json"));

		source("").fetch(context());

		assertThat(http.requested()).containsExactly(URI.create(INDIA + 1), URI.create(INDIA + 2),
				URI.create(INDIA + 3), URI.create(INDIA + 4), URI.create(INDIA + 5), URI.create(WORLDWIDE + 1));
	}

	@Test
	void dedupesGuidsAcrossQueriesAndSearchTerms() {
		serveLiveCapture();
		String other = "https://himalayas.app/jobs/api/search?q=Spring%20Boot%20Developer&";
		http.respond(other + "country=IN&sort=recent&page=1", 200, Fixtures.read("himalayas/search-page2.json"));
		http.respond(other + "worldwide=true&sort=recent&page=1", 200, Fixtures.read("himalayas/empty.json"));

		FetchBatch batch = source("").fetch(new FetchContext(RUN_START, List.of(TERM, "Spring Boot Developer")));

		// 5 + 3 + 4 jobs, with DataKrew in India page 2 and worldwide page 1, and page 2 again for the second term.
		assertThat(batch.postings()).hasSize(11);
		assertThat(batch.postings()).extracting(NormalizedPosting::externalId).doesNotHaveDuplicates();
		assertThat(batch.postings()).filteredOn(p -> p.company().equals("DataKrew Pvt. Ltd.")).hasSize(1);
		assertThat(batch.skipped()).isZero();
	}

	@Test
	void skipsJobsWithoutGuidTitleOrCompanyAndToleratesTheDocumentedShapes() {
		http.respond(INDIA + 1, 200, Fixtures.read("himalayas/search-edited.json"));
		http.respond(INDIA + 2, 200, Fixtures.read("himalayas/empty.json"));
		http.respond(WORLDWIDE + 1, 200, Fixtures.read("himalayas/search-edited.json"));
		http.respond(WORLDWIDE + 2, 200, Fixtures.read("himalayas/empty.json"));

		FetchBatch batch = source("").fetch(context());

		assertThat(batch.skipped()).as("no title, no guid, blank company; counted once across both queries").isEqualTo(3);
		assertThat(batch.postings()).hasSize(2);
		NormalizedPosting objects = batch.postings().getFirst();
		assertThat(objects.locationRestrictions()).as("{name} objects, as the docs describe")
			.containsExactly("India", "Sri Lanka");
		assertThat(objects.applyUrl()).as("no applicationLink: the Himalayas page").isEqualTo(objects.url());
		assertThat(objects.salaryText()).isEqualTo("from INR 1,200,000 per year");
		NormalizedPosting undated = batch.postings().get(1);
		assertThat(undated.postedAt()).isNull();
		assertThat(undated.description()).as("no text: preliminary only").isNull();
	}

	@Test
	void sendsTheUserAgentAndTheKeyOnlyWhenOneIsSet() {
		serveLiveCapture();

		source("").fetch(context());
		assertThat(sentHeaders).allSatisfy(headers -> {
			assertThat(headers).containsEntry("User-Agent", "job-hunt-autopilot (personal job search)");
			assertThat(headers).doesNotContainKey("Authorization");
		});

		sentHeaders.clear();
		source(" secret-key ").fetch(context());
		assertThat(sentHeaders).isNotEmpty()
			.allSatisfy(headers -> assertThat(headers).containsEntry("Authorization", "Bearer secret-key"));
	}

	@Test
	void anHttpErrorFailsTheWholeFetch() {
		http.respond(INDIA + 1, 503, "Service Unavailable");

		assertThatThrownBy(() -> source("").fetch(context())).isInstanceOf(SourceFetchException.class)
			.hasMessageContaining("HTTP 503");
	}

	@Test
	void aBodyThatIsNotTheExpectedJsonFailsTheFetch() {
		http.respond(INDIA + 1, 200, "<html>maintenance</html>");
		assertThatThrownBy(() -> source("").fetch(context())).isInstanceOf(SourceFetchException.class)
			.hasMessageContaining("not JSON");

		http.respond(INDIA + 1, 200, "{\"data\": []}");
		assertThatThrownBy(() -> source("").fetch(context())).isInstanceOf(SourceFetchException.class)
			.hasMessageContaining("no 'jobs' array");
	}

	@Test
	void aNetworkFailureFailsTheFetch() {
		// The fake has no response for the URL, as the real client fails on a refused connection.
		assertThatThrownBy(() -> source("").fetch(context())).isInstanceOf(SourceFetchException.class)
			.hasMessageContaining("request failed");
	}

	private void serveLiveCapture() {
		http.respond(INDIA + 1, 200, Fixtures.read("himalayas/search-page1.json"));
		http.respond(INDIA + 2, 200, Fixtures.read("himalayas/search-page2.json"));
		http.respond(WORLDWIDE + 1, 200, Fixtures.read("himalayas/search-worldwide.json"));
		http.respond(WORLDWIDE + 2, 200, Fixtures.read("himalayas/empty.json"));
	}

	private HimalayasJobSource source(String apiKey) {
		return new HimalayasJobSource(recording, apiKey, Duration.ZERO);
	}

	private static FetchContext context() {
		return new FetchContext(RUN_START, List.of(TERM));
	}

	private static NormalizedPosting posting(FetchBatch batch, String guid) {
		return batch.postings()
			.stream()
			.filter(p -> p.externalId().equals(guid))
			.findFirst()
			.orElseThrow(() -> new AssertionError("no posting " + guid));
	}

}

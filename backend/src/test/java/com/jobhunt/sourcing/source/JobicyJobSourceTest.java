package com.jobhunt.sourcing.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Instant;
import java.util.List;

import com.jobhunt.platform.http.FakeOutboundHttp;
import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.WorkMode;
import org.junit.jupiter.api.Test;

/** Saved Jobicy responses only: no request leaves the JVM. */
class JobicyJobSourceTest {

	private static final String FEED = "https://jobicy.com/api/jobs?count=100&industry=engineering";

	private static final String PAGE_2 = FEED + "&cursor=eyJpZCI6MTU4NTAwfQ%3D%3D";

	private static final FetchContext CONTEXT = new FetchContext(Instant.parse("2026-11-03T08:00:00Z"),
			List.of("Java Developer"));

	private final FakeOutboundHttp http = new FakeOutboundHttp();

	private final JobicyJobSource source = new JobicyJobSource(http);

	@Test
	void mapsEveryFieldOfALiveJob() {
		serveTwoPages();

		NormalizedPosting binance = posting(source.fetch(CONTEXT), "158413");

		assertThat(binance.sourceName()).isEqualTo("jobicy");
		assertThat(binance.url()).isEqualTo("https://jobicy.com/jobs/158413-backend-engineer-java-pix-1-year-contract");
		assertThat(binance.applyUrl()).as("Apply goes to the Jobicy page").isEqualTo(binance.url());
		assertThat(binance.company()).isEqualTo("Binance");
		assertThat(binance.title()).isEqualTo("Backend Engineer (Java, PIX) - 1 Year Contract");
		assertThat(binance.workMode()).isEqualTo(WorkMode.REMOTE);
		assertThat(binance.location()).isEqualTo("Remote");
		assertThat(binance.locationRestrictions()).containsExactly("Brazil");
		assertThat(binance.postedAt()).isEqualTo(Instant.parse("2026-11-02T04:26:30Z"));
		assertThat(binance.dateSemantic()).as("pubDate is the original publish time").isEqualTo(DateSemantic.PUBLISHED);
		assertThat(binance.description()).startsWith("Binance is a leading global blockchain ecosystem").doesNotContain("<");
		assertThat(binance.salaryText()).isNull();
	}

	@Test
	void readsSalaryAndGeo() {
		serveTwoPages();

		FetchBatch batch = source.fetch(CONTEXT);

		NormalizedPosting salaried = posting(batch, "158500");
		assertThat(salaried.salaryText()).isEqualTo("USD 120,000–150,000 per year");
		assertThat(salaried.locationRestrictions()).containsExactly("USA", "Canada");
		assertThat(posting(batch, "158501").locationRestrictions()).as("Anywhere is no restriction").isEmpty();
	}

	@Test
	void followsNextCursorToTheEndAndDedupesIds() {
		serveTwoPages();

		FetchBatch batch = source.fetch(CONTEXT);

		assertThat(http.requested()).containsExactly(URI.create(FEED), URI.create(PAGE_2));
		assertThat(batch.postings()).extracting(NormalizedPosting::externalId)
			.containsExactly("158413", "157726", "158500", "158501");
	}

	@Test
	void stopsAfterTenPages() {
		String endless = Fixtures.read("jobicy/feed-page1.json");
		http.respond(FEED, 200, endless).respond(PAGE_2, 200, endless);

		source.fetch(CONTEXT);

		assertThat(http.requested()).hasSize(10);
	}

	@Test
	void skipsJobsWithoutIdTitleOrAnIsoDateWithOffset() {
		http.respond(FEED, 200, Fixtures.read("jobicy/feed-bad-records.json"));

		FetchBatch batch = source.fetch(CONTEXT);

		assertThat(batch.skipped()).as("blank title, no id, unreadable pubDate, a pubDate without an offset")
			.isEqualTo(4);
		assertThat(batch.postings()).extracting(NormalizedPosting::externalId).containsExactly("158413");
	}

	@Test
	void anHttpErrorFailsTheWholeFetch() {
		http.respond(FEED, 200, Fixtures.read("jobicy/feed-page1.json")).respond(PAGE_2, 429, "Too Many Requests");

		assertThatThrownBy(() -> source.fetch(CONTEXT)).isInstanceOf(SourceFetchException.class)
			.hasMessageContaining("HTTP 429");
	}

	@Test
	void aBodyThatIsNotTheExpectedJsonFailsTheFetch() {
		http.respond(FEED, 200, "{\"jobs\": ");

		assertThatThrownBy(() -> source.fetch(CONTEXT)).isInstanceOf(SourceFetchException.class)
			.hasMessageContaining("not JSON");
	}

	private void serveTwoPages() {
		http.respond(FEED, 200, Fixtures.read("jobicy/feed-page1.json"))
			.respond(PAGE_2, 200, Fixtures.read("jobicy/feed-page2.json"));
	}

	private static NormalizedPosting posting(FetchBatch batch, String id) {
		return batch.postings()
			.stream()
			.filter(p -> p.externalId().equals(id))
			.findFirst()
			.orElseThrow(() -> new AssertionError("no posting " + id));
	}

}

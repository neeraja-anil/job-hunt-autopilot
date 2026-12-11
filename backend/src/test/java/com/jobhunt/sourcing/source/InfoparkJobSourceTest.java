package com.jobhunt.sourcing.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.jobhunt.platform.http.FakeOutboundHttp;
import com.jobhunt.platform.http.OutboundHttp;
import com.jobhunt.platform.http.OutboundResponse;
import com.jobhunt.sourcing.ContactKind;
import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.WorkMode;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

/** Saved Infopark pages only: no request leaves the JVM. */
class InfoparkJobSourceTest {

	/** 05:30 IST on 04-11-2026: the window (run start - 48h) starts at 05:30 IST on 02-11. */
	private static final Instant RUN_START = Instant.parse("2026-11-04T00:00:00Z");

	private static final FetchContext CONTEXT = new FetchContext(RUN_START, List.of("Java Developer"));

	private static final String LIST = "https://infopark.in/companies-job?page=";

	private static final String DETAILS = "https://infopark.in/company-jobs/details/";

	private final FakeOutboundHttp http = new FakeOutboundHttp();

	private final List<Map<String, String>> sentHeaders = new ArrayList<>();

	private final OutboundHttp recording = (uri, headers) -> {
		sentHeaders.add(headers);
		return http.get(uri, headers);
	};

	@Test
	void mapsEveryFieldOfALiveJob() {
		serveTwoPages();

		NormalizedPosting simelabs = posting(source().fetch(CONTEXT), "26584");

		assertThat(simelabs.sourceName()).isEqualTo("infopark");
		assertThat(simelabs.url()).isEqualTo(DETAILS + "378/26584");
		assertThat(simelabs.applyUrl()).isEqualTo(DETAILS + "378/26584");
		assertThat(simelabs.company()).isEqualTo("Simelabs - An Astek Company");
		assertThat(simelabs.title()).isEqualTo("Senior SAP ERP Consultant");
		assertThat(simelabs.workMode()).isEqualTo(WorkMode.UNKNOWN);
		assertThat(simelabs.location()).isEqualTo("Infopark, Kochi");
		assertThat(simelabs.locationRestrictions()).isEmpty();
		assertThat(simelabs.postedAt()).as("the start of 03-11-2026 in IST").isEqualTo(Instant.parse("2026-11-02T18:30:00Z"));
		assertThat(simelabs.dateSemantic()).isEqualTo(DateSemantic.DATE_ONLY);
		assertThat(simelabs.salaryText()).isNull();
		assertThat(simelabs.description()).startsWith("Experience: 8+ Years\nJob Responsibilities:\n- Design and implement")
			.contains("Required Skills & Qualifications:")
			.endsWith("- Fluency in written and spoken English is mandatory.\n\nLast date to apply: 03 Dec 2026")
			.doesNotContain("Senior SAP ERP Consultant", "share your updated resume", "<", "Infoparks Kerala");
		assertThat(simelabs.publishedContacts()).as("card phone and email; the mailto repeats the email")
			.containsExactly(new PublishedContact(ContactKind.PHONE, "04844874290"),
					new PublishedContact(ContactKind.EMAIL, "hr@simelabs.com"));
	}

	@Test
	void normalizesPhonesAndListsEveryDistinctEmail() {
		serveTwoPages();

		FetchBatch batch = source().fetch(CONTEXT);

		assertThat(posting(batch, "26540").publishedContacts()).containsExactly(
				new PublishedContact(ContactKind.PHONE, "+919539494809"),
				new PublishedContact(ContactKind.EMAIL, "hr@oleovista.com"));
		assertThat(posting(batch, "26577").publishedContacts()).as("the mailto differs from the card email")
			.containsExactly(new PublishedContact(ContactKind.PHONE, "+917306892494"),
					new PublishedContact(ContactKind.EMAIL, "hrmanager@zoiteckh.com"),
					new PublishedContact(ContactKind.EMAIL, "careers@zoiteckh.com"));
	}

	@Test
	void theSameEmailInCardAndMailtoIsOneLowerCasedContact() {
		serveTwoPages();
		http.respond(DETAILS + "378/26584", 200, Fixtures.read("infopark/detail-26584.html")
			.replace("<span>hr@simelabs.com</span>", "<span>HR@Simelabs.com</span>")
			.replace("mailto:hr@simelabs.com", "mailto:HR@SIMELABS.COM?subject=Application")
			.replace("<span>04844874290</span>", "<span>+91 95394 94809</span>"));

		assertThat(posting(source().fetch(CONTEXT), "26584").publishedContacts()).containsExactly(
				new PublishedContact(ContactKind.PHONE, "+919539494809"),
				new PublishedContact(ContactKind.EMAIL, "hr@simelabs.com"));
	}

	@Test
	void mailtoLinksOutsideTheMainContentAreNeverContacts() {
		String withChrome = Fixtures.read("infopark/detail-26577.html")
			.replace("<footer>", "<footer><a href=\"mailto:info@infopark.in\">info@infopark.in</a>");

		assertThat(InfoparkJobSource.contacts(Jsoup.parse(withChrome))).as("the footer's mailto is Infopark's own")
			.containsExactly(new PublishedContact(ContactKind.PHONE, "+917306892494"),
					new PublishedContact(ContactKind.EMAIL, "hrmanager@zoiteckh.com"),
					new PublishedContact(ContactKind.EMAIL, "careers@zoiteckh.com"));
		assertThat(InfoparkJobSource.contacts(Jsoup.parse(withChrome.replace("company-detail career-op", "career-op"))))
			.as("without .company-detail no mailto is read; the card still is")
			.containsExactly(new PublishedContact(ContactKind.PHONE, "+917306892494"),
					new PublishedContact(ContactKind.EMAIL, "hrmanager@zoiteckh.com"));
	}

	@Test
	void readsNbspSeparatedPhonesAndSeveralEmailsInACardSpanAndIgnoresShortNumbers() {
		String card = Fixtures.read("infopark/detail-26584.html")
			.replace("<span>04844874290</span>", "<span>+91&nbsp;95394&nbsp;94809</span><span>12345</span>")
			.replace("<span>hr@simelabs.com</span>", "<span>a@x.com, b@x.com</span>");

		assertThat(InfoparkJobSource.contacts(Jsoup.parse(card))).containsExactly(
				new PublishedContact(ContactKind.PHONE, "+919539494809"),
				new PublishedContact(ContactKind.EMAIL, "a@x.com"), new PublishedContact(ContactKind.EMAIL, "b@x.com"),
				new PublishedContact(ContactKind.EMAIL, "hr@simelabs.com"));
	}

	@Test
	void splitsMailtoAddressesOnSemicolonsAndDropsTrailingDots() {
		String page = Fixtures.read("infopark/detail-26584.html")
			.replace("<span>hr@simelabs.com</span>", "<span>hr@simelabs.com.</span>")
			.replace("mailto:hr@simelabs.com", "mailto:hr@simelabs.com;Jobs@Simelabs.com.");

		assertThat(InfoparkJobSource.contacts(Jsoup.parse(page))).containsExactly(
				new PublishedContact(ContactKind.PHONE, "04844874290"),
				new PublishedContact(ContactKind.EMAIL, "hr@simelabs.com"),
				new PublishedContact(ContactKind.EMAIL, "jobs@simelabs.com"));
	}

	@Test
	void aDetailPageRedirectedOffInfoparkSkipsThatJob() {
		serveTwoPages();
		OutboundHttp redirecting = (uri, headers) -> uri.toString().endsWith("/26577")
				? new OutboundResponse(URI.create("https://example.com/x"), 200, Map.of(),
						Fixtures.read("infopark/detail-26577.html").getBytes(StandardCharsets.UTF_8))
				: http.get(uri, headers);

		FetchBatch batch = new InfoparkJobSource(redirecting, Duration.ZERO).fetch(CONTEXT);

		assertThat(batch.skipped()).isEqualTo(1);
		assertThat(batch.postings()).extracting(NormalizedPosting::externalId).doesNotContain("26577").hasSize(4);
	}

	@Test
	void aListPageRedirectedOffInfoparkFailsTheWholeFetch() {
		OutboundHttp redirecting = (uri, headers) -> new OutboundResponse(URI.create("https://example.com/x"), 200,
				Map.of(), Fixtures.read("infopark/list-page1.html").getBytes(StandardCharsets.UTF_8));

		assertThatThrownBy(() -> new InfoparkJobSource(redirecting, Duration.ZERO).fetch(CONTEXT))
			.isInstanceOf(SourceFetchException.class)
			.hasMessageContaining("redirected off infopark.in");
	}

	@Test
	void aListPageWhoseRowsAllFailToParseFailsTheWholeFetch() {
		http.respond(LIST + 1, 200, Fixtures.read("infopark/list-page1.html").replace("-11-2026<", "/11/2026<"));

		assertThatThrownBy(() -> source().fetch(CONTEXT)).isInstanceOf(SourceFetchException.class)
			.hasMessageContaining("none could be read");
		assertThat(http.requested()).containsExactly(URI.create(LIST + 1));
	}

	@Test
	void aDetailPageWithoutContactsGivesNoneAndTheDescriptionIsNeverScanned() {
		serveTwoPages();

		NormalizedPosting frontend = posting(source().fetch(CONTEXT), "26539");

		assertThat(frontend.publishedContacts()).isEmpty();
		assertThat(frontend.description()).as("the text names an email, which is story 8's to find")
			.contains("Kindly send your CV to **hr@oleovista.com**");
	}

	@Test
	void emitsRowsInsideTheWindowAndStopsAfterThePageWhoseEveryRowIsOlder() {
		serveTwoPages();

		FetchBatch batch = source().fetch(CONTEXT);

		// Page 2 is all older than the window: it is fetched, page 3 is not, and its rows get no detail fetch.
		assertThat(http.requested()).containsExactly(URI.create(LIST + 1), URI.create(DETAILS + "378/26584"),
				URI.create(DETAILS + "466/26577"), URI.create(DETAILS + "59/26576"), URI.create(DETAILS + "566/26540"),
				URI.create(DETAILS + "566/26539"), URI.create(LIST + 2));
		assertThat(batch.postings()).extracting(NormalizedPosting::externalId)
			.containsExactly("26584", "26577", "26576", "26540", "26539");
		assertThat(posting(batch, "26540").postedAt()).as("two days old, still inside 48h: the store decides")
			.isEqualTo(Instant.parse("2026-11-01T18:30:00Z"));
		assertThat(batch.skipped()).isZero();
	}

	@Test
	void aRowDatedTheDayTheWindowStartsIsInside() {
		// A run at 23:00 IST on 03-11: the window starts at 23:00 IST on 01-11, so 01-11's end of day is inside it.
		serveTwoPages();
		http.respond(LIST + 3, 200, Fixtures.read("infopark/list-empty.html"));
		serveOldRowDetails();

		FetchBatch batch = source().fetch(new FetchContext(Instant.parse("2026-11-03T17:30:00Z"), List.of()));

		assertThat(batch.postings()).extracting(NormalizedPosting::externalId)
			.contains("26490", "26489")
			.doesNotContain("26470");
		assertThat(http.requested()).as("page 2 had rows inside the window, so page 3 is asked for and is empty")
			.contains(URI.create(LIST + 3))
			.doesNotContain(URI.create(DETAILS + "566/26470"));
	}

	@Test
	void stopsOnAPageWithoutALinkToTheNextOne() {
		serveTwoPages();
		http.respond(LIST + 2, 200, Fixtures.read("infopark/list-last.html"));
		http.respond(DETAILS + "566/26538", 200, Fixtures.read("infopark/detail-no-contacts.html"));

		FetchBatch batch = source().fetch(CONTEXT);

		assertThat(http.requested()).contains(URI.create(LIST + 2), URI.create(DETAILS + "566/26538"))
			.doesNotContain(URI.create(LIST + 3));
		assertThat(batch.postings()).hasSize(6);
	}

	@Test
	void stopsOnAnEmptyPage() {
		http.respond(LIST + 1, 200, Fixtures.read("infopark/list-empty.html"));

		FetchBatch batch = source().fetch(CONTEXT);

		assertThat(batch.postings()).isEmpty();
		assertThat(http.requested()).containsExactly(URI.create(LIST + 1));
	}

	@Test
	void stopsAfterFivePagesAndFetchesEachJobOnce() {
		serveTwoPages();
		for (int page = 2; page <= 6; page++) {
			http.respond(LIST + page, 200, Fixtures.read("infopark/list-page1.html"));
		}

		FetchBatch batch = source().fetch(CONTEXT);

		assertThat(http.requested()).filteredOn(uri -> uri.toString().startsWith(LIST))
			.containsExactly(URI.create(LIST + 1), URI.create(LIST + 2), URI.create(LIST + 3), URI.create(LIST + 4),
					URI.create(LIST + 5));
		assertThat(http.requested()).filteredOn(uri -> uri.toString().startsWith(DETAILS)).hasSize(5);
		assertThat(batch.postings()).hasSize(5);
	}

	@Test
	void aDetailPageThatFailsSkipsOnlyThatJob() {
		serveTwoPages();
		http.respond(DETAILS + "59/26576", 500, "Server Error");

		FetchBatch batch = source().fetch(CONTEXT);

		assertThat(batch.skipped()).isEqualTo(1);
		assertThat(batch.postings()).extracting(NormalizedPosting::externalId)
			.containsExactly("26584", "26577", "26540", "26539");
	}

	@Test
	void aDetailPageWithoutAJobBoxSkipsThatJob() {
		serveTwoPages();
		http.respond(DETAILS + "466/26577", 200, Fixtures.read("infopark/detail-no-job-box.html"));

		FetchBatch batch = source().fetch(CONTEXT);

		assertThat(batch.skipped()).isEqualTo(1);
		assertThat(batch.postings()).extracting(NormalizedPosting::externalId).doesNotContain("26577").hasSize(4);
	}

	@Test
	void aDetailRequestThatCannotBeMadeSkipsThatJob() {
		serveTwoPages();
		http.respond(DETAILS + "566/26539", 200, Fixtures.read("infopark/detail-no-contacts.html"));
		FakeOutboundHttp failing = new FakeOutboundHttp();
		OutboundHttp flaky = (uri, headers) -> uri.toString().endsWith("/26539") ? failing.get(uri, headers)
				: http.get(uri, headers);

		FetchBatch batch = new InfoparkJobSource(flaky, Duration.ZERO).fetch(CONTEXT);

		assertThat(batch.skipped()).isEqualTo(1);
		assertThat(batch.postings()).hasSize(4);
	}

	@Test
	void skipsAndCountsRowsWithAnUnreadableDateOrNoInfoparkDetailsLink() {
		http.respond(LIST + 1, 200, Fixtures.read("infopark/list-bad-rows.html"));
		http.respond(DETAILS + "378/26584", 200, Fixtures.read("infopark/detail-26584.html"));

		FetchBatch batch = source().fetch(CONTEXT);

		assertThat(batch.skipped()).isEqualTo(3);
		assertThat(batch.postings()).extracting(NormalizedPosting::externalId).containsExactly("26584");
		assertThat(http.requested()).as("never a link off infopark.in")
			.containsExactly(URI.create(LIST + 1), URI.create(DETAILS + "378/26584"));
	}

	@Test
	void aListPageThatFailsFailsTheWholeFetch() {
		http.respond(LIST + 1, 503, "Service Unavailable");

		assertThatThrownBy(() -> source().fetch(CONTEXT)).isInstanceOf(SourceFetchException.class)
			.hasMessageContaining("HTTP 503");
	}

	@Test
	void aListPageWithoutAJobTableFailsTheWholeFetch() {
		http.respond(LIST + 1, 200, Fixtures.read("infopark/list-no-table.html"));

		assertThatThrownBy(() -> source().fetch(CONTEXT)).isInstanceOf(SourceFetchException.class)
			.hasMessageContaining("no job table");
	}

	@Test
	void aLaterListPageThatFailsFailsTheWholeFetch() {
		serveTwoPages();
		http.respond(LIST + 2, 502, "Bad Gateway");

		assertThatThrownBy(() -> source().fetch(CONTEXT)).isInstanceOf(SourceFetchException.class)
			.hasMessageContaining("HTTP 502");
	}

	@Test
	void anUnreachableListFailsTheWholeFetch() {
		assertThatThrownBy(() -> source().fetch(CONTEXT)).isInstanceOf(SourceFetchException.class)
			.hasMessageContaining("Infopark request failed");
	}

	@Test
	void sendsTheGenericUserAgentAndSpacesRequestsApart() {
		serveTwoPages();
		long started = System.nanoTime();

		new InfoparkJobSource(recording, Duration.ofMillis(50)).fetch(CONTEXT);

		assertThat(sentHeaders).hasSize(7)
			.allSatisfy(headers -> assertThat(headers).containsEntry("User-Agent",
					"job-hunt-autopilot (personal job search)"));
		assertThat(Duration.ofNanos(System.nanoTime() - started)).as("six gaps between seven requests")
			.isGreaterThanOrEqualTo(Duration.ofMillis(300));
	}

	@Test
	void readsOnlyDdMmYyyyDates() {
		assertThat(InfoparkJobSource.parseDate("03-11-2026")).hasToString("2026-11-03");
		assertThat(InfoparkJobSource.parseDate(" 29-02-2028 ")).hasToString("2028-02-29");
		assertThat(InfoparkJobSource.parseDate("29-02-2026")).isNull();
		assertThat(InfoparkJobSource.parseDate("2026-11-03")).isNull();
		assertThat(InfoparkJobSource.parseDate("3rd Nov 2026")).isNull();
	}

	/** Page 1 of the live list (five rows dated 03-11 and 02-11) and an older page 2, with every detail page. */
	private void serveTwoPages() {
		http.respond(LIST + 1, 200, Fixtures.read("infopark/list-page1.html"));
		http.respond(LIST + 2, 200, Fixtures.read("infopark/list-page2-old.html"));
		http.respond(DETAILS + "378/26584", 200, Fixtures.read("infopark/detail-26584.html"));
		http.respond(DETAILS + "466/26577", 200, Fixtures.read("infopark/detail-26577.html"));
		http.respond(DETAILS + "59/26576", 200, Fixtures.read("infopark/detail-no-contacts.html"));
		http.respond(DETAILS + "566/26540", 200, Fixtures.read("infopark/detail-26540.html"));
		http.respond(DETAILS + "566/26539", 200, Fixtures.read("infopark/detail-no-contacts.html"));
	}

	private void serveOldRowDetails() {
		http.respond(DETAILS + "468/26490", 200, Fixtures.read("infopark/detail-no-contacts.html"));
		http.respond(DETAILS + "260/26489", 200, Fixtures.read("infopark/detail-no-contacts.html"));
		http.respond(DETAILS + "566/26470", 200, Fixtures.read("infopark/detail-no-contacts.html"));
	}

	private InfoparkJobSource source() {
		return new InfoparkJobSource(http, Duration.ZERO);
	}

	private static NormalizedPosting posting(FetchBatch batch, String jobId) {
		return batch.postings()
			.stream()
			.filter(posting -> posting.externalId().equals(jobId))
			.findFirst()
			.orElseThrow(() -> new AssertionError("no posting " + jobId + " in " + batch.postings()));
	}

}

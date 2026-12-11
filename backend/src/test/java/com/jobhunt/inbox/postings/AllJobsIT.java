package com.jobhunt.inbox.postings;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.platform.SettableClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The All jobs read end to end through the HTTP API (story 20, CAP-19): real server, real Postgres, the platform clock
 * fixed as in {@link MorningViewIT}. Postings, credits and Runs are inserted as earlier Runs would have left them.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, MorningViewIT.FakesConfig.class })
class AllJobsIT {

	static final Instant NOW = MorningViewIT.NOW;

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final HttpClient client = HttpClient.newHttpClient();

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private SettableClock clock;

	@BeforeEach
	void startEmpty() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, contacts_contact, contacts_posting_state,"
				+ " contacts_suppressed_value, scoring_score,"
				+ " sourcing_posting_contact, sourcing_posting_source, sourcing_posting");
		clock.set(NOW);
	}

	/** No Run inserted here is left looking active to the next test class. */
	@AfterEach
	void leaveNoRuns() {
		jdbc.execute("truncate pipeline_run cascade");
	}

	@Test
	void everyStatusMapsToItsStages() throws Exception {
		UUID scored = posting("Scored", "SCORED", null, null, Duration.ofDays(40));
		UUID prelim = posting("Prelim", "PRELIM_SCORED", null, null, Duration.ofDays(1));
		UUID contacts = posting("Contacts", "CONTACTS_READY", null, null, Duration.ofDays(2));
		UUID drafted = posting("Drafted", "DRAFTED", null, null, Duration.ofDays(3));
		UUID restored = posting("Restored", "NEW", null, NOW, Duration.ofDays(4));
		UUID fresh = posting("Fresh", "NEW", null, null, Duration.ofHours(1));
		UUID attention = posting("Attention", "NEEDS_ATTENTION", null, null, Duration.ofHours(2));
		UUID applied = posting("Applied", "APPLIED", null, null, Duration.ofDays(9));
		UUID below = posting("Below", "DROPPED", "BELOW_THRESHOLD", null, Duration.ofDays(5));
		UUID stale = posting("Stale", "DROPPED", "STALE", null, Duration.ofDays(60));
		UUID excluded = posting("Excluded", "DROPPED", "EXCLUDED", null, Duration.ofDays(6));
		UUID dismissed = posting("Dismissed", "DROPPED", "USER_DISMISSED", null, Duration.ofDays(7));

		assertThat(ids(all("status=qualified"))).containsExactly(prelim, contacts, drafted, restored, scored);
		assertThat(ids(all("status=below"))).containsExactly(below);
		assertThat(ids(all("status=too-old"))).containsExactly(stale);
		assertThat(ids(all("status=excluded"))).containsExactly(excluded);
		assertThat(ids(all("status=dismissed"))).containsExactly(dismissed);
		assertThat(ids(all("status=applied"))).containsExactly(applied);
		assertThat(ids(all("status=processing"))).as("NEW not restored, and NEEDS_ATTENTION")
			.containsExactly(fresh, attention);

		JsonNode everything = all("");
		assertThat(ids(everything)).as("every stage, newest first seen first, whatever its age")
			.containsExactly(fresh, attention, prelim, contacts, drafted, restored, below, excluded, dismissed, applied,
					scored, stale);
		assertThat(everything.get("total").asLong()).isEqualTo(12);
		assertThat(everything.get("runStartedAt").isNull()).isTrue();
		assertThat(everything.get("postings").get(0).get("stage").asString()).isEqualTo("NEW");
		assertThat(ids(all("status="))).as("a blank status is All").hasSize(12);
	}

	@Test
	void textSearchMatchesTitleCompanyOrLocationIgnoringCaseAndCombinesWithStatus() throws Exception {
		UUID byTitle = posting("Java Developer KOCHI hub", "SCORED", null, null, Duration.ofDays(1));
		UUID byLocation = posting("Backend Engineer", "SCORED", null, null, Duration.ofDays(2));
		jdbc.update("update sourcing_posting set location = 'Kochi, Kerala' where id = ?", byLocation);
		UUID byCompany = posting("Platform Engineer", "SCORED", null, null, Duration.ofDays(3));
		jdbc.update("update sourcing_posting set company = 'Kochi Labs' where id = ?", byCompany);
		UUID droppedKochi = posting("Kochi Tester", "DROPPED", "BELOW_THRESHOLD", null, Duration.ofDays(4));
		UUID other = posting("Other", "SCORED", null, null, Duration.ofDays(5));

		assertThat(ids(all("q=kochi&status=qualified"))).containsExactly(byTitle, byLocation, byCompany)
			.doesNotContain(droppedKochi, other);
		assertThat(ids(all("q=" + enc("  kOcHi ")))).containsExactly(byTitle, byLocation, byCompany, droppedKochi);
		assertThat(ids(all("q=" + enc("_")))).isEmpty();

		UUID percentWord = posting("100 percent remote", "SCORED", null, null, Duration.ofDays(6));
		UUID percentSign = posting("100% remote", "SCORED", null, null, Duration.ofDays(7));
		UUID bang = posting("Wow! Startup", "SCORED", null, null, Duration.ofDays(8));
		assertThat(ids(all("q=" + enc("100%")))).as("a LIKE wildcard is literal").containsExactly(percentSign)
			.doesNotContain(percentWord);
		assertThat(ids(all("q=" + enc("Wow!")))).as("the escape character is literal").containsExactly(bang);
	}

	@Test
	void theListIsCutTo200WithTheTotalBeforeTheCut() throws Exception {
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, normalized_company, normalized_title, normalized_location,
				    first_seen_at, stage, drop_reason)
				select gen_random_uuid(), 'https://example.com/' || n, 'https://example.com/' || n, 'Company ' || n,
				    'Java Developer', 'UNKNOWN', 'Kochi', '{}', 'PUBLISHED', 'company ' || n, 'java developer', 'kochi',
				    ?::timestamptz - make_interval(days => n), 'DROPPED', 'STALE'
				from generate_series(1, 230) n""", Timestamp.from(NOW));

		JsonNode listed = all("");
		assertThat(listed.get("postings").size()).isEqualTo(200);
		assertThat(listed.get("total").asLong()).isEqualTo(230);
		assertThat(listed.get("postings").get(0).get("company").asString()).as("newest first").isEqualTo("Company 1");
		assertThat(listed.get("postings").get(199).get("company").asString()).isEqualTo("Company 200");
		assertThat(all("q=" + enc("Company 23")).get("total").asLong()).as("23 and 230").isEqualTo(2);
	}

	@Test
	void aSourceFilterListsPostingsCreditedToItAndTheSourcesAreListed() throws Exception {
		UUID himalayas = posting("Himalayas job", "SCORED", null, null, Duration.ofDays(1));
		UUID both = posting("Both", "SCORED", null, null, Duration.ofDays(2));
		credit(both, "jobicy", Duration.ofDays(1));
		UUID naukri = posting("Naukri job", "DROPPED", "STALE", null, Duration.ofDays(3), "naukri");
		UUID linkedin = posting("LinkedIn job", "PRELIM_SCORED", null, null, Duration.ofDays(4), "linkedin");

		assertThat(ids(all("source=jobicy"))).containsExactly(both);
		assertThat(ids(all("source=himalayas"))).containsExactly(himalayas, both);
		assertThat(ids(all("source=alerts"))).as("alerts covers every alert site").containsExactly(naukri, linkedin);
		assertThat(ids(all("source=nowhere"))).isEmpty();
		assertThat(strings(all("").get("sources"))).containsExactly("himalayas", "jobicy", "linkedin", "naukri");
	}

	@Test
	void aRunFilterListsTheSourcesPostingsFirstStoredDuringThatRun() throws Exception {
		Instant start = NOW.minus(Duration.ofHours(3));
		Instant finish = NOW.minus(Duration.ofHours(2));
		UUID run = run(start, finish);
		Duration during = Duration.ofMinutes(150);
		UUID naukriNew = posting("Naukri new", "DROPPED", "STALE", null, during, "naukri");
		UUID linkedinNew = posting("LinkedIn new", "PRELIM_SCORED", null, null, during, "linkedin");
		UUID naukriBefore = posting("Naukri before", "DROPPED", "STALE", null, Duration.ofHours(5), "naukri");
		UUID naukriAfter = posting("Naukri after", "DROPPED", "STALE", null, Duration.ofHours(1), "naukri");
		UUID himalayasNew = posting("Himalayas new", "SCORED", null, null, during);
		UUID creditedDuring = posting("Seen before, credited during", "SCORED", null, null, Duration.ofDays(2));
		credit(creditedDuring, "naukri", during);
		UUID duplicateDuring = posting("Himalayas new, a Naukri duplicate", "SCORED", null, null, during);
		credit(duplicateDuring, "naukri", Duration.ofMinutes(140));
		UUID startEdge = posting("At the start", "SCORED", null, null, Duration.ofHours(3), "indeed");

		JsonNode alerts = all("run=" + run + "&source=alerts");
		assertThat(ids(alerts)).as("new postings of every alert site, not duplicates credited during the Run")
			.containsExactlyInAnyOrder(naukriNew, linkedinNew, startEdge)
			.doesNotContain(naukriBefore, naukriAfter, himalayasNew, creditedDuring, duplicateDuring);
		assertThat(alerts.get("runStartedAt").asString()).isEqualTo("2026-11-04T05:30:00+05:30");
		assertThat(ids(all("run=" + run + "&source=himalayas"))).containsExactlyInAnyOrder(himalayasNew, duplicateDuring);
		assertThat(ids(all("run=" + run + "&source=alerts&status=too-old"))).containsExactly(naukriNew);
		assertThat(ids(all("run=" + run + "&source=naukri"))).containsExactly(naukriNew);

		UUID running = run(NOW.minus(Duration.ofMinutes(30)), null);
		UUID justNow = posting("Just now", "NEW", null, null, Duration.ofMinutes(10), "naukri");
		assertThat(ids(all("run=" + running + "&source=alerts"))).as("a running Run's window ends now")
			.containsExactly(justNow);
	}

	@Test
	void badFiltersAreProblems() throws Exception {
		assertProblem(get("/api/inbox/postings/all?status=FOO"), 400);
		assertProblem(get("/api/inbox/postings/all?run=" + UUID.randomUUID()), 400);
		assertProblem(get("/api/inbox/postings/all?run=" + UUID.randomUUID() + "&source=alerts"), 404);
	}

	/** A posting first seen {@code ago} before {@link #NOW}, credited at that instant to {@code source}. */
	private UUID posting(String title, String stage, String dropReason, Instant restoredAt, Duration ago,
			String source) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, normalized_company, normalized_title, normalized_location,
				    first_seen_at, stage, drop_reason, restored_at)
				values (?, ?, ?, 'Acme', ?, 'REMOTE', 'Remote', '{}', 'PUBLISHED', 'acme', lower(?), 'remote', ?, ?, ?,
				    ?)""", id, "https://example.com/jobs/" + id, "https://example.com/apply/" + id, title, title,
				Timestamp.from(NOW.minus(ago)), stage, dropReason,
				restoredAt == null ? null : Timestamp.from(restoredAt));
		credit(id, source, ago);
		return id;
	}

	private UUID posting(String title, String stage, String dropReason, Instant restoredAt, Duration ago) {
		return posting(title, stage, dropReason, restoredAt, ago, "himalayas");
	}

	private void credit(UUID postingId, String source, Duration ago) {
		String url = "https://example.com/" + source + "/" + postingId;
		jdbc.update("""
				insert into sourcing_posting_source (id, posting_id, source_name, source_url, external_id, first_seen_at)
				values (gen_random_uuid(), ?, ?, ?, ?, ?)""", postingId, source, url, url,
				Timestamp.from(NOW.minus(ago)));
	}

	private UUID run(Instant startedAt, Instant finishedAt) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into pipeline_run (id, kind, trigger, started_at, finished_at, status)
				values (?, 'FULL', 'CRON', ?, ?, ?)""", id, Timestamp.from(startedAt),
				finishedAt == null ? null : Timestamp.from(finishedAt), finishedAt == null ? "RUNNING" : "SUCCESS");
		return id;
	}

	private JsonNode all(String query) throws Exception {
		HttpResponse<String> response = get("/api/inbox/postings/all" + (query.isEmpty() ? "" : "?" + query));
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private static String enc(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	private static List<UUID> ids(JsonNode list) {
		List<UUID> ids = new ArrayList<>();
		list.get("postings").forEach(posting -> ids.add(UUID.fromString(posting.get("id").asString())));
		return ids;
	}

	private static List<String> strings(JsonNode array) {
		List<String> values = new ArrayList<>();
		array.forEach(value -> values.add(value.asString()));
		return values;
	}

	private static void assertProblem(HttpResponse<String> response, int status) throws Exception {
		assertThat(response.statusCode()).isEqualTo(status);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("application/problem+json"));
	}

	private HttpResponse<String> get(String path) throws IOException, InterruptedException {
		return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
				HttpResponse.BodyHandlers.ofString());
	}

}

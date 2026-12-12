package com.jobhunt.inbox.postings;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.pipeline.RunTrigger;
import com.jobhunt.pipeline.Runs;
import com.jobhunt.platform.SettableClock;
import com.jobhunt.platform.llm.FakeLlmPort;
import com.jobhunt.platform.llm.LlmException;
import com.jobhunt.platform.llm.LlmUse;
import com.jobhunt.scoring.ExperienceFit;
import com.jobhunt.scoring.score.FullScoreOutput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The morning view end to end through the HTTP API (story 7): real server, real Postgres, a fixed platform clock and
 * a {@link FakeLlmPort} as Claude, and {@code Runs} that can be made to fail queuing. Postings, credits and scores are inserted as earlier Runs would have left them.
 * Covers every row of the story's I/O matrix; Restore awaits the targeted Run it starts.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, MorningViewIT.FakesConfig.class })
class MorningViewIT {

	/** 2026-11-04 08:30 IST. */
	static final Instant NOW = Instant.parse("2026-11-04T03:00:00Z");

	private static final Duration WAIT = Duration.ofSeconds(60);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final String DESCRIPTION = "Java 17 and Spring Boot.\nKafka, PostgreSQL.\n<b>not HTML</b>";

	private final HttpClient client = HttpClient.newHttpClient();

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private FakeLlmPort llm;

	@Autowired
	private SettableClock clock;

	@Autowired
	private SwitchableRuns runs;

	@BeforeEach
	void startEmpty() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, contacts_contact, contacts_posting_state,"
				+ " contacts_suppressed_value, scoring_score,"
				+ " sourcing_posting_contact, sourcing_posting_source, sourcing_posting");
		llm.reset();
		clock.set(NOW);
		runs.failWith(null);
	}

	@AfterEach
	void leaveNoRunActive() {
		await("every Run to finish", () -> count("select count(*) from pipeline_run where status = 'RUNNING'") == 0);
	}

	@Test
	void todayListsQualifyingPostingsFirstSeenInTheLast24HoursAndWeekTheLast7Days() throws Exception {
		UUID top = posting("Java Backend Developer", "SCORED", null, hoursAgo(3), DESCRIPTION);
		score(top, "FULL", 82, "A close Java fit.");
		UUID prelim = posting("Java Developer", "PRELIM_SCORED", null, hoursAgo(5), null);
		score(prelim, "PRELIM", 55, "Likely a Java fit.");
		UUID older = posting("Spring Developer", "SCORED", null, hoursAgo(30), DESCRIPTION);
		score(older, "FULL", 70, "A good fit.");
		UUID drafted = posting("Kotlin Developer", "DRAFTED", null, hoursAgo(2), DESCRIPTION);
		score(drafted, "FULL", 82, "Drafted already.");
		UUID contacts = posting("Scala Developer", "CONTACTS_READY", null, hoursAgo(6), DESCRIPTION);
		score(contacts, "FULL", 60, "Contacts found.");
		UUID waiting = posting("Restored Developer", "NEW", null, hoursAgo(4), DESCRIPTION);
		jdbc.update("update sourcing_posting set restored_at = ? where id = ?", Timestamp.from(NOW), waiting);
		UUID unscoredNew = posting("New Developer", "NEW", null, hoursAgo(1), DESCRIPTION);
		UUID applied = posting("Applied Developer", "APPLIED", null, hoursAgo(1), DESCRIPTION);
		UUID tooOld = posting("Old Developer", "SCORED", null, Duration.ofDays(8), DESCRIPTION);

		JsonNode today = list("today");
		assertThat(ids(today)).as("by score, then newest first seen; unscored last")
			.containsExactly(drafted, top, contacts, prelim, waiting);

		JsonNode first = today.get("postings").get(1);
		assertThat(first.get("title").asString()).isEqualTo("Java Backend Developer");
		assertThat(first.get("company").asString()).isEqualTo("Nuvento Pvt Ltd");
		assertThat(first.get("location").asString()).isEqualTo("Kochi, Kerala");
		assertThat(first.get("workMode").asString()).isEqualTo("HYBRID");
		assertThat(first.get("salaryText").asString()).isEqualTo("INR 900,000–1,200,000 per year");
		assertThat(first.get("postedAt").asString()).as("in IST").isEqualTo("2026-11-03T05:30:00+05:30");
		assertThat(first.get("firstSeenAt").asString()).isEqualTo("2026-11-04T05:30:00+05:30");
		assertThat(first.get("stage").asString()).isEqualTo("SCORED");
		assertThat(first.get("dropReason").isNull()).isTrue();
		assertThat(first.get("score").asInt()).isEqualTo(82);
		assertThat(first.get("scoreKind").asString()).isEqualTo("FULL");
		assertThat(first.get("scoreBand").asString()).as("82 against the full threshold 60").isEqualTo("STRONG");
		assertThat(first.get("summary").asString()).isEqualTo("A close Java fit.");
		assertThat(first.get("awaitingScore").asBoolean()).isFalse();
		assertThat(first.get("userRestored").asBoolean()).isFalse();
		assertThat(first.get("disqualifier").isNull()).isTrue();
		assertThat(first.get("prefilterRule").isNull()).isTrue();
		JsonNode restored = today.get("postings").get(4);
		assertThat(restored.get("stage").asString()).isEqualTo("NEW");
		assertThat(restored.get("awaitingScore").asBoolean()).as("restored, waiting to be scored").isTrue();
		assertThat(restored.get("score").isNull()).isTrue();
		assertThat(restored.get("scoreBand").isNull()).as("no band without a score").isTrue();
		assertThat(today.get("postings").get(3).get("scoreKind").asString()).as("preliminary").isEqualTo("PRELIM");
		assertThat(today.get("postings").get(3).get("scoreBand").asString()).as("55 against the prelim threshold 40")
			.isEqualTo("BORDERLINE");
		assertThat(today.get("postings").get(2).get("scoreBand").asString()).as("60, exactly the full threshold")
			.isEqualTo("BORDERLINE");
		assertThat(list("").get("postings").size()).as("today is the default view").isEqualTo(5);

		assertThat(ids(list("week"))).containsExactly(drafted, top, older, contacts, prelim, waiting)
			.doesNotContain(unscoredNew, applied, tooOld);
	}

	@Test
	void everySourceOfAPostingIsCreditedInListsAndDetail() throws Exception {
		UUID both = posting("Java Backend Developer", "SCORED", null, hoursAgo(3), DESCRIPTION);
		credit(both, "infopark", "https://infopark.in/company-jobs/details/2", hoursAgo(2));
		score(both, "FULL", 82, "A close Java fit.");

		JsonNode credits = list("today").get("postings").get(0).get("credits");
		assertThat(credits(credits)).containsExactly("himalayas https://himalayas.app/jobs/" + both,
				"infopark https://infopark.in/company-jobs/details/2");
		assertThat(credits(detail(both).get("posting").get("credits"))).hasSize(2);
	}

	@Test
	void belowThresholdListsDropsOfTheLast7DaysWithTheirScore() throws Exception {
		UUID below = posting("Mechanical Engineer", "DROPPED", "BELOW_THRESHOLD", Duration.ofDays(2), DESCRIPTION);
		score(below, "FULL", 31, "A poor fit.");
		UUID oldDrop = posting("Civil Engineer", "DROPPED", "BELOW_THRESHOLD", Duration.ofDays(9), DESCRIPTION);
		score(oldDrop, "FULL", 20, "A poor fit.");
		UUID excluded = posting("SAP Consultant", "DROPPED", "EXCLUDED", hoursAgo(1), DESCRIPTION);
		jdbc.update("""
				insert into scoring_score (id, posting_id, kind, prefilter_rule, profile_version, created_at, engine)
				values (gen_random_uuid(), ?, 'FULL', 'exclude.title_terms: SAP', 'v', now(), 'CLAUDE')""", excluded);

		JsonNode listed = list("below");
		assertThat(ids(listed)).containsExactly(below).doesNotContain(oldDrop, excluded);
		JsonNode posting = listed.get("postings").get(0);
		assertThat(posting.get("score").asInt()).isEqualTo(31);
		assertThat(posting.get("stage").asString()).isEqualTo("DROPPED");
		assertThat(posting.get("dropReason").asString()).isEqualTo("BELOW_THRESHOLD");
		assertThat(posting.get("scoreBand").asString()).isEqualTo("BELOW");
		assertThat(ids(list("today"))).isEmpty();
		assertThat(ids(list("week"))).isEmpty();

		UUID disqualified = posting("Java Developer (US citizens only)", "DROPPED", "EXCLUDED", hoursAgo(2), DESCRIPTION);
		score(disqualified, "FULL", 90, "Strong skills, but excluded.");
		jdbc.update("update scoring_score set disqualifier = 'US citizens only' where posting_id = ?", disqualified);
		assertThat(detail(disqualified).get("posting").get("scoreBand").asString())
			.as("a disqualified 90 is excluded, so below, not strong")
			.isEqualTo("BELOW");

		JsonNode excludedDetail = detail(excluded).get("posting");
		assertThat(excludedDetail.get("prefilterRule").asString()).isEqualTo("exclude.title_terms: SAP");
		assertThat(excludedDetail.get("score").isNull()).isTrue();
		assertThat(excludedDetail.get("scoreKind").isNull()).as("no kind without a score").isTrue();
		assertThat(excludedDetail.get("scoreBand").isNull()).as("no band without a score").isTrue();
	}

	@Test
	void aListIsSortedByScoreBeforeItIsCutTo200() throws Exception {
		UUID olderBest = posting("Principal Java Developer", "SCORED", null, hoursAgo(20), DESCRIPTION);
		score(olderBest, "FULL", 99, "The best fit.");
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, normalized_company, normalized_title, normalized_location,
				    first_seen_at, stage)
				select gen_random_uuid(), 'https://example.com/' || n, 'https://example.com/' || n, 'Company ' || n,
				    'Java Developer', 'UNKNOWN', 'Kochi', '{}', 'PUBLISHED', 'company ' || n, 'java developer', 'kochi',
				    ?::timestamptz - make_interval(secs => n), 'SCORED'
				from generate_series(1, 205) n""", Timestamp.from(NOW));
		jdbc.update("""
				insert into scoring_score (id, posting_id, kind, score, summary, model, profile_version, created_at, engine)
				select gen_random_uuid(), id, 'FULL', 60, 'A fit.', 'claude-haiku-5-5', 'v', now(), 'CLAUDE' from sourcing_posting
				where id <> ?""", olderBest);

		List<UUID> today = ids(list("today"));

		assertThat(today).hasSize(200);
		assertThat(today.getFirst()).as("older than all 205 others, but the best score").isEqualTo(olderBest);
	}

	@Test
	void dismissMovesAQualifyingPostingToDismissed() throws Exception {
		UUID posting = posting("Java Backend Developer", "SCORED", null, hoursAgo(3), DESCRIPTION);
		score(posting, "FULL", 82, "A close Java fit.");

		HttpResponse<String> response = post("/api/postings/" + posting + "/dismiss", "{\"seen\":\"SCORED\"}");

		assertThat(response.statusCode()).isEqualTo(204);
		assertThat(stage(posting)).containsExactly("DROPPED", "USER_DISMISSED");
		assertThat(ids(list("today"))).isEmpty();
		JsonNode dismissed = list("dismissed");
		assertThat(ids(dismissed)).containsExactly(posting);
		assertThat(dismissed.get("postings").get(0).get("score").asInt()).as("it keeps its score").isEqualTo(82);
		assertThat(count("select count(*) from pipeline_run")).as("Dismiss starts no Run").isZero();

		UUID contacts = posting("Scala Developer", "CONTACTS_READY", null, hoursAgo(2), DESCRIPTION);
		assertThat(post("/api/postings/" + contacts + "/dismiss", "{\"seen\":\"CONTACTS_READY\"}").statusCode())
			.isEqualTo(204);
		assertThat(stage(contacts)).containsExactly("DROPPED", "USER_DISMISSED");
	}

	@Test
	void dismissAgainstAStageThatMovedOnIs409AndChangesNothing() throws Exception {
		UUID posting = posting("Java Backend Developer", "SCORED", null, hoursAgo(3), DESCRIPTION);
		jdbc.update("update sourcing_posting set stage = 'CONTACTS_READY' where id = ?", posting);

		HttpResponse<String> response = post("/api/postings/" + posting + "/dismiss", "{\"seen\":\"SCORED\"}");

		assertProblem(response, 409);
		assertThat(stage(posting)).containsExactly("CONTACTS_READY", null);

		assertProblem(post("/api/postings/" + posting + "/dismiss", "{\"seen\":\"NEW\"}"), 400);
		assertProblem(post("/api/postings/" + posting + "/dismiss", "{}"), 400);
		assertProblem(post("/api/postings/" + UUID.randomUUID() + "/dismiss", "{\"seen\":\"SCORED\"}"), 404);
		assertThat(stage(posting)).containsExactly("CONTACTS_READY", null);
	}

	@Test
	void restoreBelowThresholdReusesTheStoredScoreWithNoClaudeCall() throws Exception {
		UUID posting = posting("Mechanical Engineer", "DROPPED", "BELOW_THRESHOLD", Duration.ofDays(2), DESCRIPTION);
		score(posting, "FULL", 31, "A poor fit.");
		jdbc.update("update sourcing_posting set attempts = 2, last_error = 'boom' where id = ?", posting);

		UUID run = restore(posting);

		assertThat(stage(posting)).as("scored, then its contacts step ran (none found)")
			.containsExactly("CONTACTS_READY", null);
		assertThat(llm.requests()).isEmpty();
		assertThat(jdbc.queryForMap("select trigger, kind, status, llm_calls from pipeline_run where id = ?", run))
			.containsEntry("trigger", "RESTORE")
			.containsEntry("kind", "TARGETED")
			.containsEntry("status", "SUCCESS")
			.containsEntry("llm_calls", 0);
		JsonNode detail = detail(posting);
		assertThat(detail.get("posting").get("score").asInt()).isEqualTo(31);
		assertThat(detail.get("posting").get("stage").asString()).isEqualTo("CONTACTS_READY");
		assertThat(detail.get("posting").get("userRestored").asBoolean()).isTrue();
		assertThat(detail.get("posting").get("awaitingScore").asBoolean()).isFalse();
		assertThat(detail.get("restoredAt").isNull()).as("the Restore ended when its Run scored it").isTrue();
		assertThat(jdbc.queryForObject("select first_seen_at from sourcing_posting where id = ?", Instant.class, posting))
			.as("first seen is unchanged").isEqualTo(NOW.minus(Duration.ofDays(2)));
		assertThat(ids(list("today"))).as("first seen 2 days ago").isEmpty();
		assertThat(ids(list("week"))).containsExactly(posting);
		assertThat(ids(list("below"))).isEmpty();
	}

	@Test
	void restoreADismissedPreliminaryPostingBringsItBackToToday() throws Exception {
		UUID posting = posting("Java Developer", "DROPPED", "USER_DISMISSED", hoursAgo(5), null);
		score(posting, "PRELIM", 55, "Likely a Java fit.");

		restore(posting);

		assertThat(stage(posting)).containsExactly("PRELIM_SCORED", null);
		assertThat(llm.requests()).isEmpty();
		assertThat(ids(list("today"))).containsExactly(posting);
		assertThat(ids(list("dismissed"))).isEmpty();
	}

	@Test
	void restoreAnUnscoredPostingScoresItAndQualifiesItWhateverTheScore() throws Exception {
		UUID stale = posting("Mechanical Engineer", "DROPPED", "STALE", hoursAgo(4), DESCRIPTION);
		llm.enqueue(LlmUse.SCORING, new FullScoreOutput(12, Optional.empty(), ExperienceFit.BELOW,
				List.of("Unrelated field"), "A poor fit."));

		restore(stale);

		assertThat(llm.requests()).hasSize(1);
		assertThat(stage(stale)).containsExactly("CONTACTS_READY", null);
		JsonNode detail = detail(stale);
		assertThat(detail.get("posting").get("score").asInt()).isEqualTo(12);
		assertThat(insights(detail)).containsExactly("Unrelated field");
		assertThat(detail.get("experienceFit").asString()).isEqualTo("BELOW");
		assertThat(ids(list("today"))).containsExactly(stale);
	}

	@Test
	void restoreAnUnscoredPostingWhoseScoreFailsFollowsTheAttemptsRule() throws Exception {
		UUID stale = posting("Java Developer", "DROPPED", "STALE", hoursAgo(4), DESCRIPTION);
		llm.enqueueFailure(LlmUse.SCORING, new LlmException("Claude refused the request"));

		UUID run = restore(stale);

		assertThat(stage(stale)).containsExactly("NEW", null);
		assertThat(jdbc.queryForObject("select attempts from sourcing_posting where id = ?", Integer.class, stale))
			.isOne();
		assertThat(jdbc.queryForObject("select status from pipeline_run where id = ?", String.class, run))
			.isEqualTo("PARTIAL");
		assertThat(detail(stale).get("posting").get("stage").asString()).isEqualTo("NEW");
	}

	@Test
	void aRestoreWhoseRunCannotBeQueuedIsStill202WithNoRunId() throws Exception {
		UUID posting = posting("Mechanical Engineer", "DROPPED", "BELOW_THRESHOLD", Duration.ofDays(2), DESCRIPTION);
		score(posting, "FULL", 31, "A poor fit.");
		runs.failWith(new IllegalStateException("The pipeline is shutting down"));

		HttpResponse<String> response = post("/api/postings/" + posting + "/restore", "");

		assertThat(response.statusCode()).isEqualTo(202);
		assertThat(JSON.readTree(response.body()).get("id").isNull()).isTrue();
		assertThat(stage(posting)).as("restored; the next full Run scores it").containsExactly("NEW", null);
		JsonNode waiting = list("week").get("postings").get(0);
		assertThat(waiting.get("id").asString()).isEqualTo(posting.toString());
		assertThat(waiting.get("awaitingScore").asBoolean()).isTrue();
	}

	@Test
	void restoreOfAPostingThatIsNotDroppedIs409AndOfAMissingOne404() throws Exception {
		UUID scored = posting("Java Backend Developer", "SCORED", null, hoursAgo(3), DESCRIPTION);

		assertProblem(post("/api/postings/" + scored + "/restore", ""), 409);
		assertThat(stage(scored)).containsExactly("SCORED", null);
		assertProblem(post("/api/postings/" + UUID.randomUUID() + "/restore", ""), 404);
		assertThat(count("select count(*) from pipeline_run")).as("no Run started").isZero();
	}

	@Test
	void listAndDetailNameTheScoringEngine() throws Exception {
		UUID keyword = posting("Java Backend Developer", "SCORED", null, hoursAgo(2), DESCRIPTION);
		jdbc.update("""
				insert into scoring_score (id, posting_id, kind, score, experience_fit, insights, summary, model,
				    profile_version, created_at, engine)
				values (gen_random_uuid(), ?, 'FULL', 100, 'WITHIN', ?, 'Title matches “Java Backend Developer”.', null,
				    'v', now(), 'KEYWORD')""", keyword, new String[] { "Title matches (40/40)" });
		UUID claude = posting("Senior Java Developer", "SCORED", null, hoursAgo(3), DESCRIPTION);
		score(claude, "FULL", 82, "A close fit.");
		UUID excluded = posting("SAP Consultant", "DROPPED", "EXCLUDED", hoursAgo(1), DESCRIPTION);
		jdbc.update("""
				insert into scoring_score (id, posting_id, kind, prefilter_rule, profile_version, created_at, engine)
				values (gen_random_uuid(), ?, 'FULL', 'exclude.title_terms: SAP', 'v', now(), 'KEYWORD')""", excluded);

		Map<UUID, String> listed = new HashMap<>();
		list("today").get("postings")
			.forEach(posting -> listed.put(UUID.fromString(posting.get("id").asString()),
					posting.get("scoreEngine").isNull() ? null : posting.get("scoreEngine").asString()));
		assertThat(listed).containsEntry(keyword, "KEYWORD").containsEntry(claude, "CLAUDE").doesNotContainKey(excluded);

		assertThat(detail(keyword).get("posting").get("scoreEngine").asString()).isEqualTo("KEYWORD");
		assertThat(insights(detail(keyword))).containsExactly("Title matches (40/40)");
		assertThat(detail(claude).get("posting").get("scoreEngine").asString()).isEqualTo("CLAUDE");
		JsonNode excludedDetail = detail(excluded).get("posting");
		assertThat(excludedDetail.has("scoreEngine")).isTrue();
		assertThat(excludedDetail.get("scoreEngine").isNull()).as("no score, no engine shown").isTrue();
	}

	@Test
	void theDetailShowsEverythingAndAnUnknownIdIs404() throws Exception {
		UUID posting = posting("Java Backend Developer", "SCORED", null, hoursAgo(3), DESCRIPTION);
		jdbc.update("""
				insert into scoring_score (id, posting_id, kind, score, experience_fit, insights, summary, model,
				    profile_version, created_at, engine)
				values (gen_random_uuid(), ?, 'FULL', 82, 'WITHIN', ?, 'A close Java fit.', 'claude-haiku-5-5', 'v',
				    now(), 'CLAUDE')""", posting, new String[] { "Spring Boot matches", "Kafka matches" });

		JsonNode detail = detail(posting);

		assertThat(detail.get("posting").get("title").asString()).isEqualTo("Java Backend Developer");
		assertThat(insights(detail)).containsExactly("Spring Boot matches", "Kafka matches");
		assertThat(detail.get("experienceFit").asString()).isEqualTo("WITHIN");
		assertThat(detail.get("description").asString()).as("as stored, plain text").isEqualTo(DESCRIPTION);
		assertThat(detail.get("applyUrl").asString()).isEqualTo("https://example.com/apply/" + posting);
		assertThat(detail.get("restoredAt").isNull()).isTrue();

		assertProblem(get("/api/inbox/postings/" + UUID.randomUUID()), 404);
		assertProblem(get("/api/inbox/postings?view=month"), 400);
	}

	@Test
	void anEmptyTodayNamesTheLastRunsTime() throws Exception {
		JsonNode before = list("today");
		assertThat(before.get("postings").size()).isZero();
		assertThat(before.get("lastRunStartedAt").isNull()).isTrue();

		jdbc.update("""
				insert into pipeline_run (id, kind, trigger, started_at, finished_at, status)
				values (gen_random_uuid(), 'FULL', 'CRON', ?, ?, 'SUCCESS')""",
				Timestamp.from(Instant.parse("2026-11-04T00:00:00Z")), Timestamp.from(Instant.parse("2026-11-04T00:10:00Z")));

		JsonNode after = list("today");
		assertThat(after.get("postings").size()).isZero();
		assertThat(after.get("lastRunStartedAt").asString()).isEqualTo("2026-11-04T05:30:00+05:30");
	}

	private static Duration hoursAgo(int hours) {
		return Duration.ofHours(hours);
	}

	/** A posting first seen {@code ago} before {@link #NOW}, credited to one Himalayas source row. */
	private UUID posting(String title, String stage, String dropReason, Duration ago, String description) {
		UUID id = UUID.randomUUID();
		Instant firstSeen = NOW.minus(ago);
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, posted_at, date_semantic, description, salary_text, normalized_company,
				    normalized_title, normalized_location, first_seen_at, stage, drop_reason)
				values (?, ?, ?, 'Nuvento Pvt Ltd', ?, 'HYBRID', 'Kochi, Kerala', '{}', ?, 'PUBLISHED', ?,
				    'INR 900,000–1,200,000 per year', 'nuvento', lower(?), 'kochi kerala', ?, ?, ?)""", id,
				"https://example.com/jobs/" + id, "https://example.com/apply/" + id, title,
				Timestamp.from(Instant.parse("2026-11-03T00:00:00Z")), description, title, Timestamp.from(firstSeen),
				stage, dropReason);
		credit(id, "himalayas", "https://himalayas.app/jobs/" + id, ago);
		return id;
	}

	private void credit(UUID postingId, String source, String url, Duration ago) {
		jdbc.update("""
				insert into sourcing_posting_source (id, posting_id, source_name, source_url, external_id, first_seen_at)
				values (gen_random_uuid(), ?, ?, ?, ?, ?)""", postingId, source, url, url,
				Timestamp.from(NOW.minus(ago)));
	}

	private void score(UUID postingId, String kind, int score, String summary) {
		jdbc.update("""
				insert into scoring_score (id, posting_id, kind, score, experience_fit, insights, summary, model,
				    profile_version, created_at, engine)
				values (gen_random_uuid(), ?, ?, ?, ?, ?, ?, 'claude-haiku-5-5', 'v', now(), 'CLAUDE')""", postingId, kind, score,
				kind.equals("FULL") ? "WITHIN" : null,
				kind.equals("FULL") ? new String[] { "Stored insight" } : new String[0], summary);
	}

	/** Restores the posting, checks the 202, and waits for the targeted Run it started. */
	private UUID restore(UUID postingId) throws Exception {
		HttpResponse<String> response = post("/api/postings/" + postingId + "/restore", "");
		assertThat(response.statusCode()).isEqualTo(202);
		UUID run = UUID.fromString(JSON.readTree(response.body()).get("id").asString());
		await("Run " + run + " to finish",
				() -> count("select count(*) from pipeline_run where id = ? and status <> 'RUNNING'", run) == 1);
		return run;
	}

	private JsonNode list(String view) throws Exception {
		HttpResponse<String> response = get("/api/inbox/postings" + (view.isEmpty() ? "" : "?view=" + view));
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private JsonNode detail(UUID postingId) throws Exception {
		HttpResponse<String> response = get("/api/inbox/postings/" + postingId);
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private static List<UUID> ids(JsonNode list) {
		List<UUID> ids = new ArrayList<>();
		list.get("postings").forEach(posting -> ids.add(UUID.fromString(posting.get("id").asString())));
		return ids;
	}

	private static List<String> credits(JsonNode credits) {
		List<String> lines = new ArrayList<>();
		credits.forEach(credit -> lines.add(credit.get("sourceName").asString() + " " + credit.get("sourceUrl").asString()));
		return lines;
	}

	private static List<String> insights(JsonNode detail) {
		List<String> insights = new ArrayList<>();
		detail.get("insights").forEach(insight -> insights.add(insight.asString()));
		return insights;
	}

	private static void assertProblem(HttpResponse<String> response, int status) throws Exception {
		assertThat(response.statusCode()).isEqualTo(status);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("application/problem+json"));
		assertThat(JSON.readTree(response.body()).get("status").asInt()).isEqualTo(status);
	}

	private List<String> stage(UUID id) {
		Map<String, Object> row = jdbc.queryForMap("select stage, drop_reason from sourcing_posting where id = ?", id);
		return Arrays.asList((String) row.get("stage"), (String) row.get("drop_reason"));
	}

	private HttpResponse<String> get(String path) throws IOException, InterruptedException {
		return client.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
	}

	private HttpResponse<String> post(String path, String body) throws IOException, InterruptedException {
		return client.send(HttpRequest.newBuilder(uri(path))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body))
			.build(), HttpResponse.BodyHandlers.ofString());
	}

	private URI uri(String path) {
		return URI.create("http://localhost:" + port + path);
	}

	private static void await(String what, BooleanSupplier condition) {
		long deadline = System.nanoTime() + WAIT.toNanos();
		while (!condition.getAsBoolean()) {
			if (System.nanoTime() > deadline) {
				throw new AssertionError("Timed out waiting for " + what);
			}
			try {
				Thread.sleep(25);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				throw new AssertionError(ex);
			}
		}
	}

	private int count(String sql, Object... args) {
		Integer count = jdbc.queryForObject(sql, Integer.class, args);
		return count == null ? 0 : count;
	}

	/** Claude as a fake, and a platform clock fixed at {@link #NOW}. */
	@TestConfiguration(proxyBeanMethods = false)
	static class FakesConfig {

		@Bean
		@Primary
		FakeLlmPort fakeLlmPort() {
			return new FakeLlmPort();
		}

		@Bean
		@Primary
		SettableClock settableClock() {
			return new SettableClock(NOW);
		}

		@Bean
		@Primary
		SwitchableRuns switchableRuns(@Qualifier("runExecutor") Runs real) {
			return new SwitchableRuns(real);
		}

		/** Drafting is {@code DraftingIT}'s: here a Restore's Run ends where the contacts step leaves the posting. */
		@Bean
		@Primary
		com.jobhunt.contacts.ContactsTestConfig.NoDrafts noDrafts() {
			return new com.jobhunt.contacts.ContactsTestConfig.NoDrafts();
		}

	}

	/** The real Runs, except that queuing a targeted Run can be made to throw. */
	static final class SwitchableRuns implements Runs {

		private final Runs real;

		private volatile RuntimeException failure;

		SwitchableRuns(Runs real) {
			this.real = real;
		}

		void failWith(RuntimeException failure) {
			this.failure = failure;
		}

		@Override
		public Optional<UUID> startFull(RunTrigger trigger) {
			return real.startFull(trigger);
		}

		@Override
		public UUID startTargeted(Collection<UUID> postingIds, RunTrigger trigger) {
			RuntimeException toThrow = failure;
			if (toThrow != null) {
				throw toThrow;
			}
			return real.startTargeted(postingIds, trigger);
		}

	}

}

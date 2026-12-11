package com.jobhunt.pipeline.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import javax.sql.DataSource;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.contacts.ContactsAttempt;
import com.jobhunt.contacts.ContactsReport;
import com.jobhunt.contacts.PostingContacts;
import com.jobhunt.pipeline.RunTrigger;
import com.jobhunt.pipeline.Runs;
import com.jobhunt.platform.llm.FakeLlmPort;
import com.jobhunt.platform.llm.LlmException;
import com.jobhunt.platform.llm.LlmRequest;
import com.jobhunt.platform.llm.LlmUse;
import com.jobhunt.scoring.ExperienceFit;
import com.jobhunt.scoring.PostingScore;
import com.jobhunt.scoring.PostingScoring;
import com.jobhunt.scoring.ScoreKind;
import com.jobhunt.scoring.ScoreQueries;
import com.jobhunt.scoring.ScoringAttempt;
import com.jobhunt.scoring.ScoringEngine;
import com.jobhunt.scoring.ScoringEngineSetting;
import com.jobhunt.scoring.ScoringEngines;
import com.jobhunt.scoring.ScoringReport;
import com.jobhunt.scoring.score.FullScoreOutput;
import com.jobhunt.scoring.score.PrelimScoreOutput;
import com.jobhunt.sourcing.CollectionReport;
import com.jobhunt.sourcing.CollectionReport.SourceResult;
import com.jobhunt.sourcing.DropReason;
import com.jobhunt.sourcing.PostingCollector;
import com.jobhunt.sourcing.PostingStages;
import com.jobhunt.sourcing.Stage;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The scoring step in real Runs (stories 6 and 6b): real Postgres, the real scoring service, a {@link FakeLlmPort} as
 * Claude, and a collector that collects nothing, so each test inserts its own {@code NEW} postings. The contacts step
 * that follows scoring records nothing here ({@link NoContacts}), so a qualified posting stays {@code SCORED} and the
 * step log read is scoring's; {@code ContactsRunIT} covers that step. Covers the I/O
 * matrix rows that need the database or a Run; {@code PrefilterTest}, {@code DecisionTest}, {@code KeywordScorerTest}
 * and {@code GoldenSetTest} cover the rules.
 * <p>
 * The fake is configured (it has a key) unless a test says otherwise, so with the default {@code auto} engine the
 * Claude cases use Claude. {@link SwitchableEngines} stands in for {@code jobhunt.scoring.engine} where a test forces
 * an engine, resolving it against the fake's key exactly as the property is.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, ScoringRunIT.FakesConfig.class })
class ScoringRunIT {

	private static final Duration WAIT = Duration.ofSeconds(60);

	private static final Instant SEEN = Instant.parse("2026-11-04T00:00:00Z");

	private static final String JAVA_DESCRIPTION = "Java 17, Spring Boot microservices, Kafka and PostgreSQL. 3-5 years.";

	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** The scoring step's run-wide row when Claude scored everything that needed scoring. */
	private static final String SCORING_DONE = "SCORING null null null SUCCESS engine CLAUDE";

	/** The same, for the keyword engine. */
	private static final String KEYWORD_DONE = "SCORING null null null SUCCESS engine KEYWORD";

	@LocalServerPort
	private int port;

	@Autowired
	private Runs runs;

	@Autowired
	private FakeLlmPort llm;

	@Autowired
	private FailingStages stages;

	@Autowired
	private SwitchableCollector collector;

	@Autowired
	private SwitchableScoring scoring;

	@Autowired
	private SwitchableEngines engines;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ScoreQueries scoreQueries;

	@Autowired
	private DataSource dataSource;

	private int inserted;

	@BeforeEach
	void startEmpty() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, contacts_contact, contacts_posting_state,"
				+ " contacts_suppressed_value, scoring_score,"
				+ " sourcing_posting_contact, sourcing_posting_source, sourcing_posting");
		llm.reset();
		stages.failAdvances(false);
		collector.failWith(null);
		scoring.failWith(null);
		engines.force(null);
		inserted = 0;
	}

	@AfterEach
	void leaveNoRunActive() {
		await("every Run to finish", () -> count("select count(*) from pipeline_run where status = 'RUNNING'") == 0);
	}

	@Test
	void aFullRunPrefiltersScoresAndDecidesEveryNewPosting() throws Exception {
		UUID java = posting("Java Backend Developer", "Nuvento", "Kochi, Kerala", "HYBRID", JAVA_DESCRIPTION, null);
		UUID mechanical = posting("Mechanical Design Engineer", "Marine Forge", "Kochi", "ONSITE", "SolidWorks.", null);
		UUID qa = posting("QA Automation Engineer (Selenium, Java)", "Testwise", "Kochi", "ONSITE", "Selenium.", null);
		UUID prelim = posting("Java Developer", "Brightcode", "Kochi", "UNKNOWN", null, null);
		UUID senior = posting("Senior Java Developer", "Orbit", "Bengaluru, Karnataka", "HYBRID", JAVA_DESCRIPTION, null);
		UUID exampleTech = posting("Java Developer", "Example Tech Pvt Ltd", "Kochi", "ONSITE", JAVA_DESCRIPTION, null);
		UUID salesforce = posting("Salesforce Developer", "Cloudreach", "Kochi", "ONSITE", "Apex.", null);
		UUID sap = posting("SAP Consultant", "Fusion", "Kochi", "ONSITE", "ABAP.", null);
		UUID lowPay = posting("Java Developer", "Smallbyte", "Kochi", "ONSITE", JAVA_DESCRIPTION,
				"INR 300,000–500,000 per year");
		UUID unknownPay = posting("Java Engineer", "Abroad", "Kochi", "ONSITE", JAVA_DESCRIPTION, "USD 3,000 per month");
		UUID usOnly = posting("Backend Engineer", "Northwind", "Remote", "REMOTE", JAVA_DESCRIPTION, null,
				"United States");
		UUID apac = posting("Backend Engineer (Java)", "Lumen", "Remote", "REMOTE", JAVA_DESCRIPTION, null, "APAC");
		UUID pune = posting("Java Developer", "Deccan", "Pune", "ONSITE", JAVA_DESCRIPTION, null);
		Map<String, Object> answers = Map.of("Java Backend Developer", full(78, null), "Mechanical Design Engineer",
				full(12, null), "QA Automation Engineer (Selenium, Java)",
				full(65, "QA, SDET or test-automation role, including \"Selenium with Java\""), "Java Developer",
				new PrelimScoreOutput(55, "Likely a Java fit."), "Senior Java Developer", full(70, null),
				"Java Engineer", full(61, null), "Backend Engineer (Java)", full(59, null));
		llm.respondWith(LlmUse.SCORING, request -> answers.get(title(request)));

		UUID run = runFull();

		assertThat(stage(java)).containsExactly("SCORED", null);
		assertThat(stage(mechanical)).containsExactly("DROPPED", "BELOW_THRESHOLD");
		assertThat(stage(qa)).containsExactly("DROPPED", "EXCLUDED");
		assertThat(stage(prelim)).containsExactly("PRELIM_SCORED", null);
		assertThat(stage(senior)).as("no title rule for senior").containsExactly("SCORED", null);
		assertThat(stage(unknownPay)).containsExactly("SCORED", null);
		assertThat(stage(apac)).containsExactly("DROPPED", "BELOW_THRESHOLD");
		for (UUID excluded : List.of(exampleTech, salesforce, sap, lowPay, usOnly, pune)) {
			assertThat(stage(excluded)).containsExactly("DROPPED", "EXCLUDED");
		}
		assertThat(llm.requests()).as("one call per posting the prefilter kept").hasSize(7);
		assertThat(llm.requests()).extracting(ScoringRunIT::company)
			.doesNotContain("Example Tech Pvt Ltd", "Cloudreach", "Fusion", "Smallbyte", "Northwind", "Deccan");

		assertThat(score(java)).containsEntry("kind", "FULL")
			.containsEntry("score", 78)
			.containsEntry("experience_fit", "WITHIN")
			.containsEntry("summary", "A Java backend fit.")
			.containsEntry("model", "claude-haiku-5-5")
			.containsEntry("prefilter_rule", null)
			.containsEntry("input_tokens", FakeLlmPort.INPUT_TOKENS);
		assertThat(insights(java)).containsExactly("Spring Boot matches", "Kafka matches");
		assertThat(score(mechanical)).as("a dropped posting keeps its score").containsEntry("score", 12);
		assertThat(score(qa)).containsEntry("score", 65)
			.containsEntry("disqualifier", "QA, SDET or test-automation role, including \"Selenium with Java\"");
		assertThat(score(prelim)).containsEntry("kind", "PRELIM").containsEntry("score", 55);
		assertThat(score(exampleTech)).containsEntry("score", null)
			.containsEntry("model", null)
			.containsEntry("prefilter_rule", "exclude.company: Example Tech");
		assertThat(score(sap)).containsEntry("prefilter_rule", "exclude.title_terms: SAP");
		assertThat(score(lowPay)).containsEntry("prefilter_rule",
				"pay_floor_lpa: 7 (stated maximum INR 300,000–500,000 per year)");
		assertThat(score(usOnly)).containsEntry("prefilter_rule", "locations.remote: restricted to United States");
		assertThat(score(pune)).containsEntry("prefilter_rule",
				"locations.onsite_hybrid: Pune is not in Kochi, Bangalore, Kerala");
		assertThat(jdbc.queryForObject("select count(distinct profile_version) from scoring_score", Integer.class))
			.isOne();

		assertThat(run(run)).containsEntry("status", "SUCCESS")
			.containsEntry("error", null)
			.containsEntry("llm_calls", 7)
			.containsEntry("llm_input_tokens", 7 * FakeLlmPort.INPUT_TOKENS)
			.containsEntry("llm_output_tokens", 7 * FakeLlmPort.OUTPUT_TOKENS);
		assertThat(steps(run)).hasSize(15).contains("COLLECTION null null null SUCCESS null", SCORING_DONE,
				"SCORING " + java + " NEW SCORED SUCCESS null", "SCORING " + prelim + " NEW PRELIM_SCORED SUCCESS null",
				"SCORING " + exampleTech + " NEW DROPPED SUCCESS null", "SCORING " + qa + " NEW DROPPED SUCCESS null");

		JsonNode health = runHealth();
		assertThat(health.get("scoring").get("engine").asString()).isEqualTo("CLAUDE");
		assertThat(health.get("scoring").get("llmConfigured").asBoolean()).isTrue();
		assertThat(engine(java)).isEqualTo("CLAUDE");
		JsonNode last = health.get("lastRun");
		assertThat(last.get("llmCalls").asInt()).isEqualTo(7);
		assertThat(last.get("llmInputTokens").asLong()).isEqualTo(7 * FakeLlmPort.INPUT_TOKENS);
		assertThat(last.get("llmOutputTokens").asLong()).isEqualTo(7 * FakeLlmPort.OUTPUT_TOKENS);

		UUID again = runFull();
		assertThat(llm.requests()).as("a scored posting is never scored again").hasSize(7);
		assertThat(steps(again)).containsExactly("COLLECTION null null null SUCCESS null", SCORING_DONE);
	}

	@Test
	void aClaudeFailureCountsAnAttemptAndTheThirdNeedsAttention() {
		UUID failing = posting("Java Backend Developer", "Nuvento", "Kochi", "HYBRID", JAVA_DESCRIPTION, null);
		UUID next = posting("Java Developer", "Brightcode", "Kochi", "UNKNOWN", null, null);
		llm.respondWith(LlmUse.SCORING, request -> title(request).equals("Java Developer")
				? new PrelimScoreOutput(50, "Possible.") : new LlmException("Claude refused the request", 12, 3, null));

		UUID first = runFull();

		assertThat(stage(failing)).containsExactly("NEW", null);
		assertThat(attempts(failing)).containsExactly(1, "Claude refused the request");
		assertThat(stage(next)).as("the step went on").containsExactly("PRELIM_SCORED", null);
		assertThat(count("select count(*) from scoring_score where posting_id = ?", failing)).isZero();
		assertThat(run(first)).containsEntry("status", "PARTIAL")
			.containsEntry("error", "Scoring failed for 1 posting(s)")
			.containsEntry("llm_calls", 2)
			.containsEntry("llm_input_tokens", 12 + FakeLlmPort.INPUT_TOKENS);
		assertThat(steps(first)).contains("SCORING " + failing + " NEW NEW FAILED Claude refused the request",
				"SCORING null null null PARTIAL engine CLAUDE; Scoring failed for 1 posting(s)");

		llm.respondWith(LlmUse.SCORING, request -> new IllegalStateException("connection reset"));
		runFull();
		assertThat(attempts(failing)).containsExactly(2, "connection reset");
		assertThat(stage(failing)).containsExactly("NEW", null);

		UUID third = runFull();
		assertThat(stage(failing)).containsExactly("NEEDS_ATTENTION", null);
		assertThat(attempts(failing)).containsExactly(3, "connection reset");
		assertThat(steps(third)).contains("SCORING " + failing + " NEW NEEDS_ATTENTION FAILED connection reset");

		runFull();
		assertThat(llm.requests()).as("NEEDS_ATTENTION is not retried by a Run").hasSize(4);
	}

	@Test
	void aPostingScoredAfterFailedAttemptsStartsTheNextStepWithNone() {
		UUID java = posting("Java Backend Developer", "Nuvento", "Kochi", "HYBRID", JAVA_DESCRIPTION, null);
		jdbc.update("update sourcing_posting set attempts = 2, last_error = 'connection reset' where id = ?", java);
		llm.enqueue(LlmUse.SCORING, full(78, null));

		runFull();

		assertThat(stage(java)).containsExactly("SCORED", null);
		assertThat(attempts(java)).as("attempts count failures at the current stage only").containsExactly(0, null);
	}

	@Test
	void theCallCapStopsTheStepAndLeavesTheRestNew() {
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, normalized_company, normalized_title,
				    normalized_location, first_seen_at, stage)
				select gen_random_uuid(), 'https://example.com/' || n, 'https://example.com/' || n, 'Company ' || n,
				    'Java Developer', 'UNKNOWN', 'Kochi', '{}', 'PUBLISHED', null, 'company ' || n, 'java developer',
				    'kochi', ?::timestamptz + make_interval(secs => n), 'NEW'
				from generate_series(1, 301) n""", Timestamp.from(SEEN));
		UUID last = jdbc.queryForObject("select id from sourcing_posting order by first_seen_at desc limit 1", UUID.class);
		inserted = 400;
		UUID afterCap = posting("Java Developer", "Example Tech", "Kochi", "ONSITE", JAVA_DESCRIPTION, null);
		llm.respondWith(LlmUse.SCORING, request -> new PrelimScoreOutput(50, "Possible."));

		UUID run = runFull();

		assertThat(llm.requests()).hasSize(300);
		assertThat(count("select count(*) from sourcing_posting where stage = 'PRELIM_SCORED'")).isEqualTo(300);
		assertThat(stage(last)).as("the 301st is left").containsExactly("NEW", null);
		assertThat(attempts(last)).containsExactly(0, null);
		assertThat(stage(afterCap)).as("the free prefilter still runs past the cap").containsExactly("DROPPED", "EXCLUDED");
		assertThat(run(run)).containsEntry("status", "PARTIAL")
			.containsEntry("error", "LLM call cap of 300 reached; 1 posting(s) left NEW")
			.containsEntry("llm_calls", 300);
		assertThat(steps(run)).contains("SCORING " + afterCap + " NEW DROPPED SUCCESS null",
				"SCORING null null null PARTIAL engine CLAUDE; LLM call cap of 300 reached; 1 posting(s) left NEW");
	}

	@Test
	void withClaudeForcedAndNoKeyThePrefilterStillRunsAndTheRestStayNew() throws Exception {
		engines.force(ScoringEngineSetting.CLAUDE);
		llm.configured(false);
		UUID exampleTech = posting("Java Developer", "Example Tech", "Kochi", "ONSITE", JAVA_DESCRIPTION, null);
		UUID java = posting("Java Backend Developer", "Nuvento", "Kochi", "HYBRID", JAVA_DESCRIPTION, null);

		UUID run = runFull();

		assertThat(stage(exampleTech)).containsExactly("DROPPED", "EXCLUDED");
		assertThat(stage(java)).containsExactly("NEW", null);
		assertThat(attempts(java)).as("no attempt counted").containsExactly(0, null);
		assertThat(llm.requests()).isEmpty();
		assertThat(run(run)).containsEntry("status", "PARTIAL")
			.containsEntry("error", "ANTHROPIC_API_KEY is not set")
			.containsEntry("llm_calls", 0);
		assertThat(steps(run)).containsExactlyInAnyOrder("COLLECTION null null null SUCCESS null",
				"SCORING " + exampleTech + " NEW DROPPED SUCCESS null",
				"SCORING null null null PARTIAL engine CLAUDE; ANTHROPIC_API_KEY is not set");
		assertThat(runHealth().get("scoring").get("engine").asString()).isEqualTo("CLAUDE");
	}

	@Test
	void withAutoAndNoKeyTheKeywordEngineDecidesEveryPostingAndTheRunIsNotPartial() throws Exception {
		llm.configured(false);
		UUID java = posting("Java Backend Developer", "Nuvento", "Kochi, Kerala", "HYBRID", JAVA_DESCRIPTION, null);
		UUID prelim = posting("Java Developer", "Brightcode", "Kochi", "UNKNOWN", null, null);
		UUID generic = posting("Product Engineer", "Shopfront", "Kochi", "UNKNOWN", null, null);
		UUID javascript = posting("JavaScript Developer", "Pixelhive", "Kochi", "ONSITE", "React. 3 years.", null);
		UUID mechanical = posting("Mechanical Design Engineer", "Marine Forge", "Kochi", "ONSITE", "SolidWorks.", null);
		UUID exampleTech = posting("Java Developer", "Example Tech", "Kochi", "ONSITE", JAVA_DESCRIPTION, null);

		UUID run = runFull();

		assertThat(stage(java)).containsExactly("SCORED", null);
		assertThat(stage(prelim)).containsExactly("PRELIM_SCORED", null);
		assertThat(stage(generic)).containsExactly("DROPPED", "BELOW_THRESHOLD");
		assertThat(stage(javascript)).containsExactly("DROPPED", "EXCLUDED");
		assertThat(stage(mechanical)).containsExactly("DROPPED", "BELOW_THRESHOLD");
		assertThat(stage(exampleTech)).as("the prefilter is shared").containsExactly("DROPPED", "EXCLUDED");
		assertThat(count("select count(*) from sourcing_posting where stage = 'NEW'")).as("none left NEW").isZero();
		assertThat(llm.requests()).isEmpty();

		assertThat(score(java)).containsEntry("kind", "FULL")
			.containsEntry("score", 100)
			.containsEntry("experience_fit", "WITHIN")
			.containsEntry("model", null)
			.containsEntry("summary", "Title matches “Java Backend Developer”; 5 of your skills; asks 3–5 years.")
			.containsEntry("input_tokens", 0L)
			.containsEntry("output_tokens", 0L);
		assertThat(insights(java)).hasSize(3);
		assertThat(engine(java)).isEqualTo("KEYWORD");
		assertThat(score(prelim)).containsEntry("kind", "PRELIM").containsEntry("score", 80);
		assertThat(score(generic)).containsEntry("score", 30);
		assertThat(score(javascript)).containsEntry("disqualifier", "JavaScript");
		assertThat(score(exampleTech)).containsEntry("score", null).containsEntry("model", null);
		assertThat(engine(exampleTech)).as("the engine in force").isEqualTo("KEYWORD");

		assertThat(run(run)).containsEntry("status", "SUCCESS")
			.containsEntry("error", null)
			.containsEntry("llm_calls", 0)
			.containsEntry("llm_input_tokens", 0L)
			.containsEntry("llm_output_tokens", 0L);
		assertThat(steps(run)).hasSize(8).contains(KEYWORD_DONE, "SCORING " + java + " NEW SCORED SUCCESS null",
				"SCORING " + prelim + " NEW PRELIM_SCORED SUCCESS null",
				"SCORING " + javascript + " NEW DROPPED SUCCESS null");

		JsonNode health = runHealth();
		assertThat(health.get("scoring").get("engine").asString()).isEqualTo("KEYWORD");
		assertThat(health.get("scoring").get("llmConfigured").asBoolean()).isFalse();
		assertThat(health.get("lastRun").get("status").asString()).isEqualTo("SUCCESS");

		llm.configured(true);
		UUID withKey = runFull();
		assertThat(llm.requests()).as("a key added later rescores nothing").isEmpty();
		assertThat(engine(java)).isEqualTo("KEYWORD");
		assertThat(steps(withKey)).containsExactly("COLLECTION null null null SUCCESS null", SCORING_DONE);
	}

	@Test
	void withKeywordForcedAndAKeyClaudeIsNeverCalled() {
		engines.force(ScoringEngineSetting.KEYWORD);
		UUID java = posting("Senior Java Engineer", "Orbit", "Kochi", "HYBRID", "Java and SQL. 4+ years.", null);
		UUID other = posting("Software Engineer", "Shopfront", "Kochi", "HYBRID", "React. 8+ years.", null);

		UUID run = runFull();

		assertThat(llm.requests()).isEmpty();
		assertThat(stage(java)).containsExactly("SCORED", null);
		assertThat(score(java)).containsEntry("score", 66).containsEntry("model", null);
		assertThat(engine(java)).isEqualTo("KEYWORD");
		assertThat(stage(other)).containsExactly("DROPPED", "BELOW_THRESHOLD");
		assertThat(score(other)).containsEntry("score", 23);
		assertThat(run(run)).containsEntry("status", "SUCCESS").containsEntry("llm_calls", 0);
	}

	@Test
	void withNoKeyARestoredPostingWithNoStoredScoreIsKeywordScoredThenQualifies() {
		llm.configured(false);
		UUID stale = posting("Mechanical Design Engineer", "Marine Forge", "Kochi", "ONSITE", "SolidWorks.", null);
		jdbc.update("update sourcing_posting set stage = 'DROPPED', drop_reason = 'STALE' where id = ?", stale);
		UUID claudeScored = posting("Java Developer", "Brightcode", "Kochi", "UNKNOWN", null, null);
		jdbc.update("update sourcing_posting set stage = 'DROPPED', drop_reason = 'USER_DISMISSED' where id = ?",
				claudeScored);
		storedScore(claudeScored, "PRELIM", 20, null);
		assertThat(stages.restore(stale)).isTrue();
		assertThat(stages.restore(claudeScored)).isTrue();

		UUID run = runs.startTargeted(List.of(stale, claudeScored), RunTrigger.RESTORE);
		awaitFinished(run);

		assertThat(llm.requests()).isEmpty();
		assertThat(stage(stale)).as("qualifies whatever the score").containsExactly("SCORED", null);
		assertThat(engine(stale)).isEqualTo("KEYWORD");
		assertThat(score(stale)).containsEntry("kind", "FULL").containsEntry("model", null);
		assertThat(restoredFlag(stale)).isTrue();
		assertThat(stage(claudeScored)).containsExactly("PRELIM_SCORED", null);
		assertThat(engine(claudeScored)).as("the stored Claude score is reused, not rescored").isEqualTo("CLAUDE");
		assertThat(score(claudeScored)).containsEntry("score", 20).containsEntry("model", "claude-haiku-5-5");
		assertThat(run(run)).containsEntry("status", "SUCCESS").containsEntry("llm_calls", 0);
	}

	@Test
	void aTargetedRunScoresOnlyItsNewPostings() {
		UUID target = posting("Java Backend Developer", "Nuvento", "Kochi", "HYBRID", JAVA_DESCRIPTION, null);
		UUID other = posting("Java Developer", "Brightcode", "Kochi", "UNKNOWN", null, null);
		UUID scored = posting("Senior Java Developer", "Orbit", "Kochi", "HYBRID", JAVA_DESCRIPTION, null);
		jdbc.update("update sourcing_posting set stage = 'SCORED' where id = ?", scored);
		llm.enqueue(LlmUse.SCORING, full(81, null));

		UUID run = runs.startTargeted(List.of(target, scored, UUID.randomUUID()), RunTrigger.MANUAL);
		awaitFinished(run);

		assertThat(stage(target)).containsExactly("SCORED", null);
		assertThat(stage(other)).containsExactly("NEW", null);
		assertThat(llm.requests()).hasSize(1);
		assertThat(run(run)).containsEntry("status", "SUCCESS").containsEntry("llm_calls", 1);
		assertThat(steps(run)).containsExactlyInAnyOrder("SCORING " + target + " NEW SCORED SUCCESS null", SCORING_DONE);
	}

	@Test
	void aFailingDecisionWriteLeavesNoScoreRow() {
		UUID java = posting("Java Backend Developer", "Nuvento", "Kochi", "HYBRID", JAVA_DESCRIPTION, null);
		llm.enqueue(LlmUse.SCORING, full(78, null));
		stages.failAdvances(true);

		UUID run = runFull();

		assertThat(stage(java)).containsExactly("NEW", null);
		assertThat(count("select count(*) from scoring_score")).as("rolled back with the stage").isZero();
		assertThat(attempts(java)).containsExactly(1, "Storing the score failed: decision write failed");
		assertThat(run(run)).containsEntry("status", "PARTIAL").containsEntry("llm_calls", 1);
		assertThat(steps(run)).contains("SCORING " + java + " NEW NEW FAILED Storing the score failed: decision write"
				+ " failed");
	}

	@Test
	void aPostingLockedByAnotherTransactionIsSkipped() throws Exception {
		UUID java = posting("Java Backend Developer", "Nuvento", "Kochi", "HYBRID", JAVA_DESCRIPTION, null);
		UUID run;
		try (Connection other = dataSource.getConnection()) {
			other.setAutoCommit(false);
			try (PreparedStatement lock = other.prepareStatement("select 1 from sourcing_posting where id = ? for update")) {
				lock.setObject(1, java);
				lock.executeQuery().close();
				run = runs.startTargeted(List.of(java), RunTrigger.MANUAL);
				awaitFinished(run);
			}
			finally {
				other.rollback();
			}
		}

		assertThat(llm.requests()).isEmpty();
		assertThat(stage(java)).containsExactly("NEW", null);
		assertThat(run(run)).containsEntry("status", "SUCCESS");
		assertThat(steps(run)).containsExactly(SCORING_DONE);
	}

	@Test
	void aPreliminaryPostingGivenItsDescriptionIsScoredAgainInFull() {
		UUID java = posting("Java Developer", "Brightcode", "Kochi", "UNKNOWN", null, null);
		llm.enqueue(LlmUse.SCORING, new PrelimScoreOutput(55, "Likely.")).enqueue(LlmUse.SCORING, full(83, null));
		runFull();
		assertThat(stage(java)).containsExactly("PRELIM_SCORED", null);

		stages.attachFullDescription(java, JAVA_DESCRIPTION);
		runFull();

		assertThat(stage(java)).containsExactly("SCORED", null);
		assertThat(count("select count(*) from scoring_score where posting_id = ?", java)).isOne();
		assertThat(score(java)).containsEntry("kind", "FULL").containsEntry("score", 83);
	}

	@Test
	void aFullRunWhoseCollectionThrowsStillScoresTheNewPostingsAndJoinsBothErrors() {
		UUID java = posting("Java Backend Developer", "Nuvento", "Kochi", "HYBRID", JAVA_DESCRIPTION, null);
		UUID failing = posting("Java Developer", "Brightcode", "Kochi", "UNKNOWN", null, null);
		llm.respondWith(LlmUse.SCORING, request -> title(request).equals("Java Developer")
				? new LlmException("Claude API error (HTTP 529): overloaded") : full(78, null));
		collector.failWith(new IllegalStateException("source store down"));

		UUID run = runFull();

		assertThat(stage(java)).containsExactly("SCORED", null);
		assertThat(attempts(failing)).containsExactly(1, "Claude API error (HTTP 529): overloaded");
		assertThat(run(run)).containsEntry("status", "FAILED")
			.containsEntry("error", "Collection failed: source store down; Scoring failed for 1 posting(s)")
			.containsEntry("llm_calls", 2);
		assertThat(steps(run)).containsExactlyInAnyOrder(
				"COLLECTION null null null FAILED Collection failed: source store down",
				"SCORING " + java + " NEW SCORED SUCCESS null",
				"SCORING " + failing + " NEW NEW FAILED Claude API error (HTTP 529): overloaded",
				"SCORING null null null PARTIAL engine CLAUDE; Scoring failed for 1 posting(s)");
	}

	@Test
	void aScoringStepThatThrowsFailsTheRun() {
		UUID java = posting("Java Backend Developer", "Nuvento", "Kochi", "HYBRID", JAVA_DESCRIPTION, null);
		scoring.failWith(new IllegalStateException("database went away"));

		UUID run = runFull();

		assertThat(stage(java)).containsExactly("NEW", null);
		assertThat(run(run)).containsEntry("status", "FAILED")
			.containsEntry("error", "Scoring failed: database went away");
		assertThat(steps(run)).containsExactly("COLLECTION null null null SUCCESS null",
				"SCORING null null null FAILED Scoring failed: database went away");
	}

	@Test
	void aRestoredPostingWithAStoredScoreOfItsKindQualifiesWithNoClaudeCall() {
		UUID full = posting("Mechanical Design Engineer", "Marine Forge", "Kochi", "ONSITE", "SolidWorks.", null);
		UUID prelim = posting("Java Developer", "Brightcode", "Kochi", "UNKNOWN", null, null);
		UUID disqualified = posting("QA Automation Engineer", "Testwise", "Kochi", "ONSITE", "Selenium.", null);
		storedScore(full, "FULL", 31, null);
		storedScore(prelim, "PRELIM", 20, null);
		storedScore(disqualified, "FULL", 70, "QA, SDET or test-automation role");
		restored(full, prelim, disqualified);

		UUID run = runs.startTargeted(List.of(full, prelim, disqualified), RunTrigger.RESTORE);
		awaitFinished(run);

		assertThat(llm.requests()).as("the stored scores decide").isEmpty();
		assertThat(stage(full)).containsExactly("SCORED", null);
		assertThat(stage(prelim)).containsExactly("PRELIM_SCORED", null);
		assertThat(stage(disqualified)).as("a disqualifier does not stop a Restore").containsExactly("SCORED", null);
		assertThat(score(full)).containsEntry("score", 31).containsEntry("kind", "FULL");
		assertThat(restoredFlag(full)).isTrue();
		assertThat(restoredFlag(prelim)).isTrue();
		assertThat(run(run)).containsEntry("status", "SUCCESS").containsEntry("llm_calls", 0);
		assertThat(steps(run)).contains("SCORING " + full + " NEW SCORED SUCCESS null",
				"SCORING " + prelim + " NEW PRELIM_SCORED SUCCESS null", SCORING_DONE);

		PostingScore read = scoreQueries.scoresFor(List.of(full, UUID.randomUUID())).get(full);
		assertThat(read).isEqualTo(new PostingScore(full, ScoreKind.FULL, 31, "Stored summary.",
				List.of("Stored insight"), ExperienceFit.WITHIN, null, null, true, ScoringEngine.CLAUDE));
		assertThat(scoreQueries.scoresFor(List.of(full, prelim, UUID.randomUUID()))).containsOnlyKeys(full, prelim);
	}

	@Test
	void aRestoredPostingWithNoUsableScoreIsScoredWithNoPrefilterAndQualifiesWhateverTheScore() {
		UUID exampleTech = posting("Java Developer", "Example Tech", "Kochi", "ONSITE", JAVA_DESCRIPTION, null);
		jdbc.update("""
				insert into scoring_score (id, posting_id, kind, prefilter_rule, profile_version, created_at, engine)
				values (gen_random_uuid(), ?, 'FULL', 'exclude.company: Example Tech', 'v', now(), 'CLAUDE')""", exampleTech);
		UUID stale = posting("Mechanical Design Engineer", "Marine Forge", "Kochi", "ONSITE", "SolidWorks.", null);
		UUID described = posting("Java Backend Developer", "Nuvento", "Kochi", "HYBRID", JAVA_DESCRIPTION, null);
		storedScore(described, "PRELIM", 50, null);
		restored(exampleTech, stale, described);
		Map<String, Object> answers = Map.of("Java Developer", full(12, null), "Mechanical Design Engineer",
				full(5, null), "Java Backend Developer", full(58, null));
		llm.respondWith(LlmUse.SCORING, request -> answers.get(title(request)));

		UUID run = runs.startTargeted(List.of(exampleTech, stale, described), RunTrigger.RESTORE);
		awaitFinished(run);

		assertThat(llm.requests()).as("no prefilter; a preliminary score does not decide a described posting")
			.hasSize(3);
		assertThat(stage(exampleTech)).containsExactly("SCORED", null);
		assertThat(stage(stale)).containsExactly("SCORED", null);
		assertThat(stage(described)).containsExactly("SCORED", null);
		assertThat(score(exampleTech)).containsEntry("score", 12).containsEntry("prefilter_rule", null);
		assertThat(score(described)).containsEntry("kind", "FULL").containsEntry("score", 58);
		assertThat(restoredFlag(exampleTech)).isTrue();
		assertThat(run(run)).containsEntry("status", "SUCCESS").containsEntry("llm_calls", 3);
	}

	@Test
	void aRestoreLastsOnlyUntilThePostingLeavesNew() {
		UUID prelim = posting("Java Developer", "Brightcode", "Kochi", "UNKNOWN", null, null);
		jdbc.update("update sourcing_posting set stage = 'DROPPED', drop_reason = 'USER_DISMISSED' where id = ?", prelim);
		storedScore(prelim, "PRELIM", 55, null);
		assertThat(stages.restore(prelim)).isTrue();

		awaitFinished(runs.startTargeted(List.of(prelim), RunTrigger.RESTORE));
		assertThat(stage(prelim)).containsExactly("PRELIM_SCORED", null);
		assertThat(jdbc.queryForObject("select restored_at from sourcing_posting where id = ?", Instant.class, prelim))
			.as("cleared on leaving NEW").isNull();

		assertThat(stages.attachFullDescription(prelim, JAVA_DESCRIPTION)).isTrue();
		llm.enqueue(LlmUse.SCORING, full(20, null));
		awaitFinished(runs.startTargeted(List.of(prelim), RunTrigger.MANUAL));

		assertThat(llm.requests()).hasSize(1);
		assertThat(stage(prelim)).as("scored on the threshold again").containsExactly("DROPPED", "BELOW_THRESHOLD");
		assertThat(score(prelim)).containsEntry("kind", "FULL").containsEntry("score", 20);
		assertThat(restoredFlag(prelim)).isFalse();
	}

	@Test
	void aRestoredPostingWhoseScoreFailsFollowsTheAttemptsRule() {
		UUID stale = posting("Java Backend Developer", "Nuvento", "Kochi", "HYBRID", JAVA_DESCRIPTION, null);
		restored(stale);
		llm.enqueueFailure(LlmUse.SCORING, new LlmException("Claude refused the request"));

		UUID run = runs.startTargeted(List.of(stale), RunTrigger.RESTORE);
		awaitFinished(run);

		assertThat(stage(stale)).containsExactly("NEW", null);
		assertThat(attempts(stale)).containsExactly(1, "Claude refused the request");
		assertThat(run(run)).containsEntry("status", "PARTIAL");
	}

	@Test
	void theScoreRowChecksTieTheModelToTheEngine() {
		UUID posting = posting("Java Developer", "Brightcode", "Kochi", "UNKNOWN", null, null);
		String insert = """
				insert into scoring_score (id, posting_id, kind, score, summary, model, profile_version, created_at,
				    engine)
				values (gen_random_uuid(), ?, 'PRELIM', 80, 'A fit.', ?, 'v', now(), ?)""";

		assertThatThrownBy(() -> jdbc.update(insert, posting, "claude-haiku-5-5", "KEYWORD"))
			.as("a keyword score has no model").isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("scoring_score_model_check");
		assertThatThrownBy(() -> jdbc.update(insert, posting, null, "CLAUDE"))
			.as("a Claude score has a model").isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("scoring_score_model_check");
		assertThatThrownBy(() -> jdbc.update("""
				insert into scoring_score (id, posting_id, kind, score, summary, model, profile_version, created_at)
				values (gen_random_uuid(), ?, 'PRELIM', 80, 'A fit.', 'm', 'v', now())""", posting))
			.as("every row names its engine").isInstanceOf(DataIntegrityViolationException.class);
		assertThat(jdbc.update(insert, posting, null, "KEYWORD")).isOne();
	}

	private void storedScore(UUID postingId, String kind, int score, String disqualifier) {
		jdbc.update("""
				insert into scoring_score (id, posting_id, kind, score, disqualifier, experience_fit, insights, summary,
				    model, profile_version, created_at, engine)
				values (gen_random_uuid(), ?, ?, ?, ?, ?, ?, 'Stored summary.', 'claude-haiku-5-5', 'v', now(), 'CLAUDE')""",
				postingId, kind, score, disqualifier, kind.equals("FULL") ? "WITHIN" : null,
				kind.equals("FULL") ? new String[] { "Stored insight" } : new String[0]);
	}

	/** As the user's Restore leaves them: {@code NEW}, with {@code restored_at} set. */
	private void restored(UUID... postingIds) {
		for (UUID id : postingIds) {
			jdbc.update("update sourcing_posting set restored_at = now() where id = ?", id);
		}
	}

	private boolean restoredFlag(UUID postingId) {
		return Boolean.TRUE.equals(jdbc.queryForObject("select user_restored from scoring_score where posting_id = ?",
				Boolean.class, postingId));
	}

	private static FullScoreOutput full(int score, String disqualifier) {
		return new FullScoreOutput(score, Optional.ofNullable(disqualifier), ExperienceFit.WITHIN,
				List.of("Spring Boot matches", "Kafka matches"), "A Java backend fit.");
	}

	private static String title(LlmRequest<?> request) {
		return line(request, "Title: ");
	}

	private static String company(LlmRequest<?> request) {
		return line(request, "Company: ");
	}

	private static String line(LlmRequest<?> request, String prefix) {
		return request.prompt().lines().filter(l -> l.startsWith(prefix)).findFirst().orElseThrow()
			.substring(prefix.length());
	}

	private UUID posting(String title, String company, String location, String workMode, String description,
			String salary, String... restrictions) {
		UUID id = UUID.randomUUID();
		inserted++;
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, salary_text, normalized_company,
				    normalized_title, normalized_location, first_seen_at, stage)
				values (?, ?, ?, ?, ?, ?, ?, ?, 'PUBLISHED', ?, ?, lower(?), lower(?), lower(?), ?, 'NEW')""", id,
				"https://example.com/" + id, "https://example.com/" + id, company, title, workMode, location,
				restrictions, description, salary, company, title, location,
				Timestamp.from(SEEN.plusSeconds(inserted)));
		return id;
	}

	private UUID runFull() {
		UUID id = runs.startFull(RunTrigger.MANUAL).orElseThrow();
		awaitFinished(id);
		return id;
	}

	private List<String> stage(UUID id) {
		Map<String, Object> row = jdbc.queryForMap("select stage, drop_reason from sourcing_posting where id = ?", id);
		return Arrays.asList((String) row.get("stage"), (String) row.get("drop_reason"));
	}

	private List<Object> attempts(UUID id) {
		Map<String, Object> row = jdbc.queryForMap("select attempts, last_error from sourcing_posting where id = ?", id);
		return Arrays.asList(row.get("attempts"), row.get("last_error"));
	}

	private Map<String, Object> score(UUID postingId) {
		return jdbc.queryForMap("select kind, score, disqualifier, prefilter_rule, experience_fit, summary, model,"
				+ " profile_version, input_tokens, output_tokens from scoring_score where posting_id = ?", postingId);
	}

	private String engine(UUID postingId) {
		return jdbc.queryForObject("select engine from scoring_score where posting_id = ?", String.class, postingId);
	}

	private List<String> insights(UUID postingId) {
		return jdbc.queryForList("select unnest(insights) from scoring_score where posting_id = ?", String.class,
				postingId);
	}

	private Map<String, Object> run(UUID id) {
		return jdbc.queryForMap("select status, error, llm_calls, llm_input_tokens, llm_output_tokens from pipeline_run"
				+ " where id = ?", id);
	}

	/**
	 * The Run's step rows, without the contacts and drafting steps' (see {@link NoContacts}: nothing reaches them here;
	 * {@code ContactsRunIT} and {@code DraftingIT} cover those steps).
	 */
	private List<String> steps(UUID runId) {
		return jdbc.queryForList("select step || ' ' || coalesce(posting_id::text, 'null') || ' '"
				+ " || coalesce(stage_before, 'null') || ' ' || coalesce(stage_after, 'null') || ' ' || outcome || ' '"
				+ " || coalesce(error, 'null') from pipeline_run_step where run_id = ? and step not in ('CONTACTS', 'DRAFTING')"
				+ " order by started_at, step", String.class, runId);
	}

	private JsonNode runHealth() throws Exception {
		try (HttpClient client = HttpClient.newHttpClient()) {
			HttpResponse<String> response = client.send(
					HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/run-health")).GET().build(),
					HttpResponse.BodyHandlers.ofString());
			assertThat(response.statusCode()).isEqualTo(200);
			return JSON.readTree(response.body());
		}
	}

	private void awaitFinished(UUID id) {
		await("Run " + id + " to finish",
				() -> count("select count(*) from pipeline_run where id = ? and status <> 'RUNNING'", id) == 1);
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

	/** Claude as a fake, a collector that collects nothing, and stage changes that a test can make fail. */
	@TestConfiguration(proxyBeanMethods = false)
	static class FakesConfig {

		@Bean
		@Primary
		FakeLlmPort fakeLlmPort() {
			return new FakeLlmPort();
		}

		@Bean
		@Primary
		SwitchableCollector emptyCollector() {
			return new SwitchableCollector();
		}

		@Bean
		@Primary
		SwitchableScoring switchableScoring(@Qualifier("postingScoringService") PostingScoring real) {
			return new SwitchableScoring(real);
		}

		@Bean
		@Primary
		FailingStages failingStages(@Qualifier("postingStageService") PostingStages real) {
			return new FailingStages(real);
		}

		@Bean
		@Primary
		NoContacts noContacts() {
			return new NoContacts();
		}

		@Bean
		@Primary
		SwitchableEngines switchableEngines(@Qualifier("scoringEngineService") ScoringEngines real, FakeLlmPort llm) {
			return new SwitchableEngines(real, llm);
		}

	}

	/** A contacts step that records nothing and moves nothing, so these tests end where scoring leaves postings. */
	static final class NoContacts implements PostingContacts {

		@Override
		public ContactsReport recordAllScored(Consumer<ContactsAttempt> onAttempt) {
			return new ContactsReport(0, 0, 0);
		}

		@Override
		public ContactsReport recordScored(Collection<UUID> postingIds, Consumer<ContactsAttempt> onAttempt) {
			return new ContactsReport(0, 0, 0);
		}

	}

	/** The real engine choice ({@code jobhunt.scoring.engine}, default {@code auto}), unless a test forces one. */
	static final class SwitchableEngines implements ScoringEngines {

		private final ScoringEngines real;

		private final FakeLlmPort llm;

		private volatile ScoringEngineSetting forced;

		SwitchableEngines(ScoringEngines real, FakeLlmPort llm) {
			this.real = real;
			this.llm = llm;
		}

		/** As if {@code jobhunt.scoring.engine} were {@code setting}; {@code null} for the configured one. */
		void force(ScoringEngineSetting setting) {
			this.forced = setting;
		}

		@Override
		public Active active() {
			ScoringEngineSetting setting = forced;
			return setting == null ? real.active() : Active.of(setting, llm.configured());
		}

	}

	/** Collects nothing, successfully, unless set to throw. */
	static final class SwitchableCollector implements PostingCollector {

		private volatile RuntimeException failure;

		void failWith(RuntimeException failure) {
			this.failure = failure;
		}

		@Override
		public CollectionReport collect(Instant runStart) {
			RuntimeException toThrow = failure;
			if (toThrow != null) {
				throw toThrow;
			}
			return new CollectionReport(runStart, List.of(new SourceResult("jobicy", 0, 0, 0, 0, 0, 0, false, null)));
		}

	}

	/** The real scoring service, unless set to throw. */
	static final class SwitchableScoring implements PostingScoring {

		private final PostingScoring real;

		private volatile RuntimeException failure;

		SwitchableScoring(PostingScoring real) {
			this.real = real;
		}

		void failWith(RuntimeException failure) {
			this.failure = failure;
		}

		@Override
		public ScoringReport scoreAllNew(Consumer<ScoringAttempt> onAttempt) {
			throwIfSet();
			return real.scoreAllNew(onAttempt);
		}

		@Override
		public ScoringReport scoreNew(Collection<UUID> postingIds, Consumer<ScoringAttempt> onAttempt) {
			throwIfSet();
			return real.scoreNew(postingIds, onAttempt);
		}

		private void throwIfSet() {
			RuntimeException toThrow = failure;
			if (toThrow != null) {
				throw toThrow;
			}
		}

	}

	/** The real stage changes, except that {@code advanceStage} can be made to throw. */
	static final class FailingStages implements PostingStages {

		private final PostingStages real;

		private final AtomicBoolean failAdvances = new AtomicBoolean();

		FailingStages(PostingStages real) {
			this.real = real;
		}

		void failAdvances(boolean fail) {
			failAdvances.set(fail);
		}

		@Override
		public boolean advanceStage(UUID postingId, Stage expectedFrom, Stage to) {
			if (failAdvances.get()) {
				throw new IllegalStateException("decision write failed");
			}
			return real.advanceStage(postingId, expectedFrom, to);
		}

		@Override
		public boolean drop(UUID postingId, Stage expectedFrom, DropReason reason) {
			return real.drop(postingId, expectedFrom, reason);
		}

		@Override
		public boolean restore(UUID postingId) {
			return real.restore(postingId);
		}

		@Override
		public boolean markApplied(UUID postingId) {
			return real.markApplied(postingId);
		}

		@Override
		public boolean attachFullDescription(UUID postingId, String description) {
			return real.attachFullDescription(postingId, description);
		}

		@Override
		public boolean attachFullDescriptionIfPreliminary(UUID postingId, String description) {
			return real.attachFullDescriptionIfPreliminary(postingId, description);
		}

		@Override
		public Optional<RecordedFailure> recordFailure(UUID postingId, Stage expectedFrom, String error) {
			return real.recordFailure(postingId, expectedFrom, error);
		}

	}

}

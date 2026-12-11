package com.jobhunt.pipeline.run;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.pipeline.RunTrigger;
import com.jobhunt.pipeline.Runs;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.scoring.score.KeywordScorer;
import com.jobhunt.scoring.score.ScoreResult;
import com.jobhunt.sourcing.PostingForScoring;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The keyword engine set by the real property ({@code jobhunt.scoring.engine=keyword}), with a call cap of 1 that it
 * must ignore, and a keyword scorer that a test can make throw. Targeted Runs only, so nothing is collected.
 */
@SpringBootTest(properties = { "jobhunt.scoring.engine=keyword", "jobhunt.scoring.max-llm-calls-per-run=1" })
@Import({ TestcontainersConfiguration.class, KeywordEngineRunIT.Config.class })
class KeywordEngineRunIT {

	private static final Duration WAIT = Duration.ofSeconds(60);

	private static final String DESCRIPTION = "Java 17, Spring Boot microservices, Kafka and PostgreSQL. 3-5 years.";

	@Autowired
	private Runs runs;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private BreakableKeywordScorer keyword;

	private int inserted;

	@BeforeEach
	void startEmpty() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, contacts_contact, contacts_posting_state,"
				+ " contacts_suppressed_value, scoring_score,"
				+ " sourcing_posting_contact, sourcing_posting_source, sourcing_posting");
		keyword.failWith(null);
		inserted = 0;
	}

	@AfterEach
	void leaveNoRunActive() {
		await(() -> count("select count(*) from pipeline_run where status = 'RUNNING'") == 0);
	}

	@Test
	void theCallCapDoesNotLimitTheKeywordEngine() {
		List<UUID> postings = List.of(posting("Java Backend Developer", DESCRIPTION),
				posting("Java Developer", null), posting("Senior Java Engineer", DESCRIPTION),
				posting("Product Engineer", null));

		UUID run = targeted(postings);

		assertThat(count("select count(*) from sourcing_posting where stage = 'NEW'")).as("all decided").isZero();
		assertThat(count("select count(*) from scoring_score where engine = 'KEYWORD' and model is null")).isEqualTo(4);
		assertThat(jdbc.queryForMap("select status, error, llm_calls from pipeline_run where id = ?", run))
			.containsEntry("status", "SUCCESS")
			.containsEntry("error", null)
			.containsEntry("llm_calls", 0);
		assertThat(jdbc.queryForObject("select error from pipeline_run_step where run_id = ? and step = 'SCORING'"
				+ " and posting_id is null",
				String.class, run))
			.isEqualTo("engine KEYWORD");
	}

	@Test
	void aKeywordScorerFailureFollowsTheAttemptsRule() {
		UUID posting = posting("Java Backend Developer", DESCRIPTION);
		keyword.failWith(new IllegalStateException("keyword scorer broke"));

		UUID first = targeted(List.of(posting));
		assertThat(stage(posting)).containsExactly("NEW", 1, "keyword scorer broke");
		assertThat(jdbc.queryForMap("select status, error, llm_calls from pipeline_run where id = ?", first))
			.containsEntry("status", "PARTIAL")
			.containsEntry("error", "Scoring failed for 1 posting(s)")
			.containsEntry("llm_calls", 0);

		targeted(List.of(posting));
		targeted(List.of(posting));

		assertThat(stage(posting)).containsExactly("NEEDS_ATTENTION", 3, "keyword scorer broke");
		assertThat(count("select count(*) from scoring_score")).isZero();
		assertThat(jdbc.queryForList("select coalesce(error, '') from pipeline_run_step", String.class))
			.noneMatch(error -> error.contains("Claude") || error.contains("ANTHROPIC"));
	}

	private UUID targeted(List<UUID> postingIds) {
		UUID run = runs.startTargeted(postingIds, RunTrigger.MANUAL);
		await(() -> count("select count(*) from pipeline_run where id = ? and status <> 'RUNNING'", run) == 1);
		return run;
	}

	private UUID posting(String title, String description) {
		UUID id = UUID.randomUUID();
		inserted++;
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, normalized_company, normalized_title,
				    normalized_location, first_seen_at, stage)
				values (?, ?, ?, 'Nuvento', ?, 'UNKNOWN', 'Kochi', '{}', 'PUBLISHED', ?, 'nuvento', lower(?), 'kochi', ?,
				    'NEW')""", id, "https://example.com/" + id, "https://example.com/" + id, title, description, title,
				Timestamp.from(Instant.parse("2026-11-04T00:00:00Z").plusSeconds(inserted)));
		return id;
	}

	private List<Object> stage(UUID id) {
		Map<String, Object> row = jdbc.queryForMap("select stage, attempts, last_error from sourcing_posting where id = ?",
				id);
		return Arrays.asList(row.get("stage"), row.get("attempts"), row.get("last_error"));
	}

	private int count(String sql, Object... args) {
		Integer count = jdbc.queryForObject(sql, Integer.class, args);
		return count == null ? 0 : count;
	}

	private static void await(BooleanSupplier condition) {
		long deadline = System.nanoTime() + WAIT.toNanos();
		while (!condition.getAsBoolean()) {
			if (System.nanoTime() > deadline) {
				throw new AssertionError("Timed out waiting for the Runs to finish");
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

	@TestConfiguration(proxyBeanMethods = false)
	static class Config {

		@Bean
		@Primary
		BreakableKeywordScorer breakableKeywordScorer(CandidateProfile profile) {
			return new BreakableKeywordScorer(profile);
		}

	}

	/** The real keyword scorer, unless set to throw. */
	static final class BreakableKeywordScorer extends KeywordScorer {

		private volatile RuntimeException failure;

		BreakableKeywordScorer(CandidateProfile profile) {
			super(profile);
		}

		void failWith(RuntimeException failure) {
			this.failure = failure;
		}

		@Override
		public ScoreResult score(PostingForScoring posting) {
			RuntimeException toThrow = failure;
			if (toThrow != null) {
				throw toThrow;
			}
			return super.score(posting);
		}

	}

}

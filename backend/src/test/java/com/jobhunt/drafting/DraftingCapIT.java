package com.jobhunt.drafting;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.pipeline.RunTrigger;
import com.jobhunt.pipeline.Runs;
import com.jobhunt.platform.llm.FakeLlmPort;
import com.jobhunt.platform.llm.LlmUse;
import com.jobhunt.scoring.ExperienceFit;
import com.jobhunt.scoring.score.FullScoreOutput;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

/**
 * The one per-Run Claude call cap across scoring and drafting (story 11): with a cap of 1, a Run whose scoring step
 * spends it leaves its {@code CONTACTS_READY} postings undrafted and is {@code PARTIAL}.
 */
@SpringBootTest
@Import({ TestcontainersConfiguration.class, DraftingIT.FakesConfig.class })
@TestPropertySource(properties = "jobhunt.scoring.max-llm-calls-per-run=1")
class DraftingCapIT {

	@Autowired
	private Runs runs;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private FakeLlmPort llm;

	@Test
	void scoringsCallsCountTowardTheCapThatStopsDrafting() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, contacts_contact,"
				+ " contacts_posting_state, contacts_suppressed_value, scoring_score, sourcing_posting_contact,"
				+ " sourcing_posting_source, sourcing_posting");
		llm.reset();
		llm.enqueue(LlmUse.SCORING, new FullScoreOutput(80, Optional.empty(), ExperienceFit.WITHIN, List.of("Fits."),
				"A good fit."));
		UUID scored = posting("NEW");
		UUID ready = posting("CONTACTS_READY");

		UUID run = runs.startFull(RunTrigger.MANUAL).orElseThrow();
		long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
		while (jdbc.queryForObject("select status from pipeline_run where id = ?", String.class, run).equals("RUNNING")) {
			assertThat(System.nanoTime()).as("the Run finishes").isLessThan(deadline);
			Thread.onSpinWait();
		}

		assertThat(jdbc.queryForObject("select stage from sourcing_posting where id = ?", String.class, ready))
			.isEqualTo("CONTACTS_READY");
		assertThat(jdbc.queryForObject("select stage from sourcing_posting where id = ?", String.class, scored))
			.as("scored with the one call, then left undrafted").isEqualTo("CONTACTS_READY");
		assertThat(jdbc.queryForMap("select status, error, llm_calls from pipeline_run where id = ?", run))
			.containsEntry("status", "PARTIAL")
			.containsEntry("llm_calls", 1)
			.containsEntry("error", "LLM call cap of 1 reached; 2 posting(s) left CONTACTS_READY");
		assertThat(llm.requests()).extracting(request -> request.use()).containsExactly(LlmUse.SCORING);
		assertThat(jdbc.queryForObject("select count(*) from drafting_draft", Integer.class)).isZero();
	}

	private UUID posting(String stage) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, normalized_company, normalized_title,
				    normalized_location, first_seen_at, stage)
				values (?, ?, ?, ?, 'Java Developer', 'HYBRID', 'Kochi', '{}', 'PUBLISHED',
				    'Java 17, Spring Boot microservices, Kafka. 3-5 years.', lower(?), 'java developer', 'kochi', ?, ?)""",
				id, "https://example.com/" + id, "https://example.com/" + id, "Co " + id, "Co " + id,
				Timestamp.from(DraftingIT.NOW.minusSeconds(600)), stage);
		return id;
	}

}

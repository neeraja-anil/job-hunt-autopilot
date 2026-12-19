package com.jobhunt.drafting;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Duration;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import com.jobhunt.ElsewhereProfileConfig;
import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.pipeline.RunTrigger;
import com.jobhunt.pipeline.Runs;
import com.jobhunt.platform.SettableClock;
import com.jobhunt.platform.llm.FakeLlmPort;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Drafting for a candidate who is not the test profile's ({@link ElsewhereProfileConfig}: based in Pune, "can join in
 * 30 days"), through a real Run with the free engine and the tests' copy of the example template, which says
 * {@code {base_city}} and {@code {availability}}: the email names the profile's city and availability, never the
 * example's "Kochi" or "can join immediately".
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, ElsewhereProfileConfig.class })
class ElsewhereDraftingIT {

	private static final Duration WAIT = Duration.ofSeconds(60);

	private static final String DESCRIPTION = "We are hiring a backend engineer: Spring Boot, Kafka and REST APIs.";

	@Autowired
	private Runs runs;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private FakeLlmPort llm;

	@Autowired
	private DraftQueries draftQueries;

	@Autowired
	private SettableClock clock;

	@BeforeEach
	void startEmpty() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, resumes_version,"
				+ " contacts_contact, contacts_posting_state, contacts_suppressed_value, scoring_score,"
				+ " sourcing_posting_contact, sourcing_posting_source, sourcing_posting");
		llm.reset();
		llm.configured(false);
		clock.set(ElsewhereProfileConfig.NOW);
	}

	@AfterEach
	void leaveNoRunActive() {
		await("every Run to finish", () -> count("select count(*) from pipeline_run where status = 'RUNNING'") == 0);
	}

	@Test
	void anOnSitePostingInThePuneBaseCityIsDraftedWithTheProfilesCityAndAvailability() {
		UUID posting = posting("Java Developer", "Puneco", "ONSITE", "Pune, Maharashtra");

		runFull();

		assertThat(jdbc.queryForObject("select stage from sourcing_posting where id = ?", String.class, posting))
			.isEqualTo("DRAFTED");
		PostingDraft draft = draftQueries.forPosting(posting).orElseThrow();
		assertThat(draft.engine()).isEqualTo(DraftEngine.FREE);
		assertThat(draft.generatedSubject())
			.isEqualTo("Java Developer at Puneco: Java/Spring Boot engineer, 3+ yrs, can join in 30 days")
			.doesNotContain("can join immediately");
		assertThat(draft.generatedBody())
			.contains("I'm based in Pune, happy to work from the Pune office, and can join in 30 days.")
			.doesNotContain("can join immediately", "Kochi", "{");
	}

	private UUID posting(String title, String company, String workMode, String location) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, normalized_company, normalized_title,
				    normalized_location, first_seen_at, stage)
				values (?, ?, ?, ?, ?, ?, ?, '{}', 'PUBLISHED', ?, lower(?), lower(?), lower(?), ?, 'CONTACTS_READY')""",
				id, "https://example.com/" + id, "https://example.com/" + id, company, title, workMode, location,
				DESCRIPTION, company, title, location, Timestamp.from(ElsewhereProfileConfig.NOW.minusSeconds(3600)));
		return id;
	}

	private void runFull() {
		UUID id = runs.startFull(RunTrigger.MANUAL).orElseThrow();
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

}

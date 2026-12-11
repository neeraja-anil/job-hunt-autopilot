package com.jobhunt.sourcing.posting;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.contacts.ContactActivity;
import com.jobhunt.contacts.ContactsTestConfig;
import com.jobhunt.platform.SettableClock;
import com.jobhunt.sourcing.PostingQueries;
import com.jobhunt.sourcing.PostingStages;
import com.jobhunt.sourcing.Stage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * What {@code tracking} calls in other modules (story 9): {@code sourcing.findByDedupeKey} and {@code markApplied},
 * and {@code contacts.touch}.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, ContactsTestConfig.class })
class PostingApplyIT {

	private static final Instant NOW = ContactsTestConfig.NOW;

	@Autowired
	private PostingQueries queries;

	@Autowired
	private PostingStages stages;

	@Autowired
	private ContactActivity activity;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private SettableClock clock;

	@BeforeEach
	void startEmpty() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, contacts_contact, contacts_posting_state,"
				+ " contacts_suppressed_value, scoring_score, sourcing_posting_contact, sourcing_posting_source,"
				+ " sourcing_posting");
		clock.set(NOW);
	}

	@ParameterizedTest
	@EnumSource(value = Stage.class, names = { "NEW", "PRELIM_SCORED", "SCORED", "CONTACTS_READY", "DRAFTED" })
	void markAppliedMovesAnyNonTerminalPostingToApplied(Stage stage) {
		UUID id = posting(stage.name(), null, "Simelabs", "Java Developer", "Kochi", "{}", Duration.ofHours(1));
		jdbc.update("update sourcing_posting set restored_at = ? where id = ? and stage = 'NEW'",
				Timestamp.from(NOW.minusSeconds(60)), id);

		assertThat(stages.markApplied(id)).isTrue();

		Map<String, Object> row = jdbc.queryForMap("select stage, restored_at from sourcing_posting where id = ?", id);
		assertThat(row).containsEntry("stage", "APPLIED").containsEntry("restored_at", null);
	}

	@ParameterizedTest
	@EnumSource(value = Stage.class, names = { "APPLIED", "DROPPED", "NEEDS_ATTENTION" })
	void markAppliedLeavesATerminalPostingUnchanged(Stage stage) {
		UUID id = posting(stage.name(), stage == Stage.DROPPED ? "BELOW_THRESHOLD" : null, "Simelabs",
				"Java Developer", "Kochi", "{}", Duration.ofHours(1));

		assertThat(stages.markApplied(id)).isFalse();

		assertThat(jdbc.queryForObject("select stage from sourcing_posting where id = ?", String.class, id))
			.isEqualTo(stage.name());
		assertThat(stages.markApplied(UUID.randomUUID())).as("unknown").isFalse();
	}

	@Test
	void findByDedupeKeyMatchesAsDedupeDoesWithinTheLast30Days() {
		UUID earliest = posting("SCORED", null, "Simelabs Pvt. Ltd", "Java Developer", "Kochi", "{}",
				Duration.ofDays(20));
		posting("SCORED", null, "Simelabs", "Java Developer", "Kochi", "{}", Duration.ofDays(2));
		UUID dropped = posting("DROPPED", "BELOW_THRESHOLD", "Nuvento", "Java Developer", "Remote", "{}",
				Duration.ofDays(1));
		posting("SCORED", null, "Zoho", "Java Developer", "Chennai", "{}", Duration.ofDays(31));
		posting("SCORED", null, "Acme", "Java Developer", "Remote", "{India}", Duration.ofDays(1));

		assertThat(queries.findByDedupeKey("SIMELABS", "java  developer", "kochi")).as("the earliest first seen")
			.contains(earliest);
		assertThat(queries.findByDedupeKey("Nuvento", "Java Developer", "Remote")).as("any stage").contains(dropped);
		assertThat(queries.findByDedupeKey("Zoho", "Java Developer", "Chennai")).as("first seen 31 days ago")
			.isEmpty();
		assertThat(queries.findByDedupeKey("Acme", "Java Developer", "Remote")).as("its key has restrictions")
			.isEmpty();
		assertThat(queries.findByDedupeKey("Simelabs", "Java Developer", null)).isEmpty();
		assertThat(count("select count(*) from sourcing_posting")).isEqualTo(5);
	}

	@Test
	void touchSetsTheLastContactActivityCreatingTheStateRowWhenMissing() {
		UUID fresh = posting("SCORED", null, "Simelabs", "Java Developer", "Kochi", "{}", Duration.ofHours(1));
		UUID marked = posting("SCORED", null, "Nuvento", "Java Developer", "Kochi", "{}", Duration.ofHours(1));
		jdbc.update("insert into contacts_posting_state (posting_id, not_found_at, last_activity_at) values (?, ?, ?)",
				marked, Timestamp.from(NOW.minus(Duration.ofDays(80))), Timestamp.from(NOW.minus(Duration.ofDays(80))));

		activity.touch(fresh);
		activity.touch(marked);

		assertThat(jdbc.queryForMap("select not_found_at, last_activity_at from contacts_posting_state"
				+ " where posting_id = ?", fresh))
			.containsEntry("not_found_at", null)
			.containsEntry("last_activity_at", Timestamp.from(NOW));
		assertThat(jdbc.queryForMap("select not_found_at, last_activity_at from contacts_posting_state"
				+ " where posting_id = ?", marked))
			.as("not found is kept")
			.containsEntry("not_found_at", Timestamp.from(NOW.minus(Duration.ofDays(80))))
			.containsEntry("last_activity_at", Timestamp.from(NOW));
	}

	private UUID posting(String stage, String dropReason, String company, String title, String location,
			String restrictions, Duration age) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, normalized_company, normalized_title, normalized_location,
				    first_seen_at, stage, drop_reason)
				values (?, ?, ?, ?, ?, 'HYBRID', ?, ?::text[], 'PUBLISHED', ?, ?, ?, ?, ?, ?)""", id,
				"https://example.com/" + id, "https://example.com/" + id, company, title, location, restrictions,
				Normalization.company(company), Normalization.title(title),
				Normalization.location(location, restrictions.equals("{}") ? List.of()
						: List.of(restrictions.substring(1, restrictions.length() - 1))),
				Timestamp.from(NOW.minus(age)), stage, dropReason);
		return id;
	}

	private int count(String sql) {
		Integer count = jdbc.queryForObject(sql, Integer.class);
		return count == null ? 0 : count;
	}

}

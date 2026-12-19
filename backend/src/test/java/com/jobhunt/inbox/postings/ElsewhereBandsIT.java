package com.jobhunt.inbox.postings;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.jobhunt.ElsewhereProfileConfig;
import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.platform.SettableClock;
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
 * Score badges follow the profile's thresholds through {@code InboxPostingsService}, not only {@code ScoreBand.of}:
 * on {@link ElsewhereProfileConfig}'s thresholds, full 70 (strong from 90) and prelim 50, not the test profile's 60
 * and 40, the morning view bands full scores 95, 85, 75 and 65 as strong, borderline, borderline and below, and a
 * preliminary 45 as below.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, ElsewhereProfileConfig.class })
class ElsewhereBandsIT {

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
		clock.set(ElsewhereProfileConfig.NOW);
	}

	@Test
	void scoreBandsFollowTheProfilesThresholds() throws Exception {
		UUID strong = posting("Senior Java Developer", 5);
		score(strong, "FULL", 95);
		UUID strongOnTheDefault = posting("Java Backend Developer", 1);
		score(strongOnTheDefault, "FULL", 85);
		UUID borderline = posting("Spring Developer", 2);
		score(borderline, "FULL", 75);
		UUID borderlineOnTheDefault = posting("Java Developer", 3);
		score(borderlineOnTheDefault, "FULL", 65);
		UUID prelim = posting("Java Engineer", 4);
		score(prelim, "PRELIM", 45);
		jdbc.update("update sourcing_posting set stage = 'PRELIM_SCORED', description = null where id = ?", prelim);

		Map<UUID, String> bands = new LinkedHashMap<>();
		list("week").get("postings")
			.forEach(posting -> bands.put(UUID.fromString(posting.get("id").asString()),
					posting.get("scoreBand").asString()));

		assertThat(bands).containsExactly(Map.entry(strong, "STRONG"), Map.entry(strongOnTheDefault, "BORDERLINE"),
				Map.entry(borderline, "BORDERLINE"), Map.entry(borderlineOnTheDefault, "BELOW"),
				Map.entry(prelim, "BELOW"));
		assertThat(detail(strongOnTheDefault).get("posting").get("scoreBand").asString())
			.as("85 against the full threshold 70: strong needs 90")
			.isEqualTo("BORDERLINE");
		assertThat(detail(borderlineOnTheDefault).get("posting").get("scoreBand").asString())
			.as("65 is under the full threshold 70")
			.isEqualTo("BELOW");
		assertThat(detail(prelim).get("posting").get("scoreBand").asString())
			.as("a preliminary 45 is under the prelim threshold 50 (borderline on 40)")
			.isEqualTo("BELOW");
	}

	/** A scored posting first seen {@code hoursAgo} before {@link ElsewhereProfileConfig#NOW}. */
	private UUID posting(String title, int hoursAgo) {
		UUID id = UUID.randomUUID();
		Timestamp firstSeen = Timestamp.from(ElsewhereProfileConfig.NOW.minus(Duration.ofHours(hoursAgo)));
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, normalized_company, normalized_title,
				    normalized_location, first_seen_at, stage)
				values (?, ?, ?, 'Puneco', ?, 'HYBRID', 'Pune', '{}', 'PUBLISHED', 'Java 17 and Spring Boot.', 'puneco',
				    lower(?), 'pune', ?, 'SCORED')""", id, "https://example.com/jobs/" + id,
				"https://example.com/apply/" + id, title, title, firstSeen);
		jdbc.update("""
				insert into sourcing_posting_source (id, posting_id, source_name, source_url, external_id, first_seen_at)
				values (gen_random_uuid(), ?, 'himalayas', ?, ?, ?)""", id, "https://himalayas.app/jobs/" + id,
				id.toString(), firstSeen);
		return id;
	}

	/** Inserted as {@code MorningViewIT} does: a full score with its experience fit and insights, a prelim without. */
	private void score(UUID postingId, String kind, int score) {
		boolean full = kind.equals("FULL");
		jdbc.update("""
				insert into scoring_score (id, posting_id, kind, score, experience_fit, insights, summary, model,
				    profile_version, created_at, engine)
				values (gen_random_uuid(), ?, ?, ?, ?, ?, 'A fit.', 'claude-haiku-5-5', 'v', now(), 'CLAUDE')""",
				postingId, kind, score, full ? "WITHIN" : null,
				full ? new String[] { "Stored insight" } : new String[0]);
	}

	private JsonNode list(String view) throws Exception {
		HttpResponse<String> response = get("/api/inbox/postings?view=" + view);
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private JsonNode detail(UUID postingId) throws Exception {
		HttpResponse<String> response = get("/api/inbox/postings/" + postingId);
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private HttpResponse<String> get(String path) throws Exception {
		return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
				HttpResponse.BodyHandlers.ofString());
	}

}

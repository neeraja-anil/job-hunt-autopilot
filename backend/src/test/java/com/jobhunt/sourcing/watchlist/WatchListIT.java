package com.jobhunt.sourcing.watchlist;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.platform.SettableClock;
import com.jobhunt.platform.http.FakeOutboundHttp;
import com.jobhunt.platform.http.SwitchableHttp;
import com.jobhunt.sourcing.source.AshbyJobSource;
import com.jobhunt.sourcing.source.AtsTestSources;
import com.jobhunt.sourcing.source.Fixtures;
import com.jobhunt.sourcing.source.GreenhouseJobSource;
import com.jobhunt.sourcing.source.HimalayasJobSource;
import com.jobhunt.sourcing.source.HimalayasTestSources;
import com.jobhunt.sourcing.source.InfoparkJobSource;
import com.jobhunt.sourcing.source.InfoparkTestSources;
import com.jobhunt.sourcing.source.LeverJobSource;
import com.jobhunt.sourcing.source.WorkableJobSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The watch list (story 15) end to end through the HTTP API: real server, real Postgres, real pastes and full Runs
 * (the free keyword scorer and drafts; the test key is blank), a settable platform clock, and an {@code OutboundHttp}
 * fake serving board responses, so no request reaches a real host. Every adapter, and the probe, is replaced by one
 * without its pause between requests. Himalayas, Jobicy and Infopark get no response and fail every Run, which does not
 * matter here. Covers every row of the story's I/O matrix.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "spring.main.allow-bean-definition-overriding=true")
@Import({ TestcontainersConfiguration.class, WatchListIT.FakesConfig.class })
class WatchListIT {

	/** 2026-11-09 08:00 IST. */
	static final Instant DAY_1 = Instant.parse("2026-11-09T02:30:00Z");

	static final Instant DAY_2 = DAY_1.plus(Duration.ofDays(1));

	private static final Duration WAIT = Duration.ofSeconds(60);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final String GREENHOUSE_API = "https://boards-api.greenhouse.io/v1/boards/";

	private static final String LEVER_API = "https://api.lever.co/v0/postings/";

	private static final String ASHBY_API = "https://api.ashbyhq.com/posting-api/job-board/";

	private static final String WORKABLE_API = "https://www.workable.com/api/accounts/";

	private static final String DESCRIPTION = """
			We are hiring a Java Backend Developer in Kochi.

			You will build microservices with Java 17, Spring Boot, Kafka, PostgreSQL and Docker.
			3+ years of experience required.""";

	private final HttpClient client = HttpClient.newHttpClient();

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private SettableClock clock;

	@Autowired
	private SwitchableHttp http;

	private FakeOutboundHttp outbound;

	@BeforeEach
	void startEmpty() {
		await("every Run to finish", () -> count("select count(*) from pipeline_run where status = 'RUNNING'") == 0);
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, contacts_contact, contacts_posting_state, contacts_suppressed_value,"
				+ " scoring_score, sourcing_posting_contact, sourcing_posting_source, sourcing_posting,"
				+ " sourcing_source_baseline, sourcing_watchlist_company, sourcing_watchlist_probe");
		clock.set(DAY_1);
		outbound = new FakeOutboundHttp();
		http.use(outbound);
	}

	@AfterEach
	void leftNoRunActive() {
		await("every Run to finish", () -> count("select count(*) from pipeline_run where status = 'RUNNING'") == 0);
	}

	// --- Auto-add, baseline, next Run (and the acceptance criterion) ----------------------------------------------

	@Test
	void aPasteWhoseApplyLinkIsOnAGreenhouseBoardAddsItAndRunsCollectItsNewPostings() throws Exception {
		paste("https://boards.greenhouse.io/acme/jobs/123", "Java Backend Developer", "Acme Payments",
				"Kochi, Kerala");

		JsonNode entry = single(watchList().get("active"));
		assertThat(entry.get("company").asString()).isEqualTo("Acme Payments");
		assertThat(entry.get("ats").asString()).isEqualTo("GREENHOUSE");
		assertThat(entry.get("boardToken").asString()).isEqualTo("acme");
		assertThat(entry.get("boardUrl").asString()).isEqualTo("https://job-boards.greenhouse.io/acme");
		assertThat(entry.get("status").asString()).isEqualTo("ACTIVE");
		assertThat(entry.get("origin").asString()).isEqualTo("APPLY_URL");
		assertThat(entry.get("lastFetchedAt").isNull()).isTrue();
		assertThat(watchList().get("proposals")).isEmpty();
		assertThat(count("select count(*) from sourcing_watchlist_probe")).as("a board link: no name guess").isZero();

		// Baseline: the board's first Run stores its 5 jobs as stale.
		serveGreenhouse("acme", jobs("acme", 1, 2, 3, 4, 5));
		UUID first = fullRun();

		assertThat(outbound.requested()).contains(URI.create(GREENHOUSE_API + "acme/jobs?content=true"));
		assertThat(count("select count(*) from sourcing_posting_source where source_name = 'greenhouse'")).isEqualTo(5);
		assertThat(count("select count(*) from sourcing_posting p join sourcing_posting_source s on s.posting_id = p.id"
				+ " where s.source_name = 'greenhouse' and p.stage = 'DROPPED' and p.drop_reason = 'STALE'"))
			.isEqualTo(5);
		assertThat(jdbc.queryForList("select source_key from sourcing_source_baseline where source_key like '%:%'",
				String.class)).containsExactly("greenhouse:acme");
		assertThat(runSource(first, "greenhouse")).containsEntry("fetched", 5)
			.containsEntry("new_postings", 5)
			.containsEntry("eligible", 0)
			.containsEntry("error", null);
		assertThat(jdbc.queryForObject("select external_id from sourcing_posting_source where source_name = 'greenhouse'"
				+ " order by external_id limit 1", String.class)).isEqualTo("acme:1");
		assertThat(jdbc.queryForObject("select distinct p.company from sourcing_posting p join sourcing_posting_source s"
				+ " on s.posting_id = p.id where s.source_name = 'greenhouse'", String.class))
			.as("the watch list's company").isEqualTo("Acme Payments");
		JsonNode fetched = single(watchList().get("active"));
		assertThat(fetched.get("lastJobCount").asInt()).isEqualTo(5);
		assertThat(fetched.get("lastError").isNull()).isTrue();
		assertThat(java.time.OffsetDateTime.parse(fetched.get("lastFetchedAt").asString()).toInstant()).isEqualTo(DAY_1);

		// Next Run: one new job is inserted eligible; the other five are already seen.
		clock.set(DAY_2);
		serveGreenhouse("acme", jobs("acme", 1, 2, 3, 4, 5, 6));
		UUID second = fullRun();

		assertThat(runSource(second, "greenhouse")).containsEntry("fetched", 6)
			.containsEntry("new_postings", 1)
			.containsEntry("eligible", 1)
			.containsEntry("error", null);
		assertThat(count("select count(*) from sourcing_posting p join sourcing_posting_source s on s.posting_id = p.id"
				+ " where s.external_id = 'acme:6' and (p.stage <> 'DROPPED' or p.drop_reason <> 'STALE')")).isEqualTo(1);
		assertThat(count("select count(*) from sourcing_posting_source where source_name = 'greenhouse'")).isEqualTo(6);
	}

	@Test
	void anAtsWithNoBoardsHasNoRunRow() throws Exception {
		UUID run = fullRun();

		assertThat(jdbc.queryForList("select source_name from pipeline_run_source where run_id = ? order by 1",
				String.class, run)).containsExactly("himalayas", "infopark", "jobicy");
	}

	// --- Board fails -------------------------------------------------------------------------------------------

	@Test
	void aFailingBoardLosesNothingOfAnotherBoardOfTheSameAts() throws Exception {
		addByUrl("https://boards.greenhouse.io/acme", "Acme Payments", jobs("acme", 1, 2));
		addByUrl("https://boards.greenhouse.io/gone", "Gone Corp", jobs("gone", 7));
		serveGreenhouse("acme", jobs("acme", 1, 2));
		outbound.respond(GREENHOUSE_API + "gone/jobs?content=true", 404, "{\"status\":404,\"error\":\"Job not found\"}");

		UUID run = fullRun();

		assertThat(runSource(run, "greenhouse")).as("the Greenhouse row is not failed")
			.containsEntry("fetched", 2)
			.containsEntry("new_postings", 2)
			.containsEntry("error", null);
		assertThat(count("select count(*) from sourcing_posting_source where external_id like 'acme:%'")).isEqualTo(2);
		assertThat(jdbc.queryForList("select source_key from sourcing_source_baseline where source_key like '%:%'",
				String.class)).as("the failing board has no baseline yet").containsExactly("greenhouse:acme");
		Map<String, Object> gone = jdbc.queryForMap(
				"select last_error, last_job_count, last_fetched_at from sourcing_watchlist_company where board_token = 'gone'");
		assertThat((String) gone.get("last_error")).contains("404");
		assertThat(gone.get("last_job_count")).isNull();
		assertThat(gone.get("last_fetched_at")).isNotNull();
	}

	@Test
	void anAtsFailsOnlyWhenEveryBoardFailsAndBadJsonFailsThatBoard() throws Exception {
		addByUrl("https://jobs.lever.co/acme", "Acme Payments", "[]");
		outbound.respond(LEVER_API + "acme?mode=json", 200, "<html>down for maintenance</html>");

		UUID run = fullRun();

		assertThat((String) runSource(run, "lever").get("error")).startsWith("Every board failed: acme: ")
			.contains("not JSON");
		assertThat(jdbc.queryForObject("select last_error from sourcing_watchlist_company where board_token = 'acme'",
				String.class)).contains("not JSON");
	}

	@Test
	void eachAtsIsCollectedWithItsOwnRunRow() throws Exception {
		addByUrl("https://job-boards.greenhouse.io/vercel", "Vercel", Fixtures.read("greenhouse/board.json"));
		addByUrl("https://jobs.lever.co/leverdemo", "Lever Demo", Fixtures.read("lever/board.json"));
		addByUrl("https://jobs.ashbyhq.com/ashby", "Ashby", Fixtures.read("ashby/board.json"));
		addByUrl("https://apply.workable.com/huggingface/", "Hugging Face", Fixtures.read("workable/board.json"));

		UUID run = fullRun();

		assertThat(jdbc.queryForList("select source_name || ' ' || fetched || ' ' || new_postings"
				+ " from pipeline_run_source where run_id = ? and error is null order by 1", String.class, run))
			.containsExactly("ashby 3 3", "greenhouse 2 2", "lever 4 4", "workable 3 3");
		assertThat(jdbc.queryForList("select distinct source_name || ' ' || work_mode from sourcing_posting p"
				+ " join sourcing_posting_source s on s.posting_id = p.id where s.source_name <> 'paste' order by 1",
				String.class))
			.containsExactly("ashby HYBRID", "ashby REMOTE", "greenhouse UNKNOWN", "lever HYBRID", "lever ONSITE",
					"lever REMOTE", "lever UNKNOWN", "workable HYBRID", "workable REMOTE");
		assertThat(jdbc.queryForList("select source_key from sourcing_source_baseline where source_key like '%:%'"
				+ " order by 1", String.class))
			.containsExactly("ashby:ashby", "greenhouse:vercel", "lever:leverdemo", "workable:huggingface");
	}

	@Test
	void aBoardFailingWhileStoringKeepsNothingAndLosesNothingOfAnotherBoard() throws Exception {
		addByUrl("https://jobs.lever.co/acme", "Acme Payments", Fixtures.read("lever/board.json"));
		// A job, then one dated beyond timestamptz's range: the first is inserted, then the board's batch fails.
		String broken = "[" + leverJob("broken", "b1", "Java Developer", 1788199939703L) + ","
				+ leverJob("broken", "b2", "Java Backend Developer", 9_900_000_000_000_000L) + "]";
		addByUrl("https://jobs.lever.co/broken", "Broken Labs", broken);

		UUID run = fullRun();

		assertThat(runSource(run, "lever")).as("the Lever row is not failed")
			.containsEntry("fetched", 4)
			.containsEntry("new_postings", 4)
			.containsEntry("error", null);
		assertThat(count("select count(*) from sourcing_posting_source where external_id like 'broken:%'")).isZero();
		assertThat(count("select count(*) from sourcing_posting where company = 'Broken Labs'")).isZero();
		assertThat(count("select count(*) from sourcing_posting_source where external_id like 'leverdemo:%'"
				+ " or external_id like 'acme:%'")).isEqualTo(4);
		assertThat(jdbc.queryForList("select source_key from sourcing_source_baseline where source_key like '%:%'",
				String.class)).containsExactly("lever:acme");
		JsonNode page = watchList().get("active");
		JsonNode failed = null;
		for (JsonNode entry : page) {
			if (entry.get("boardToken").asString().equals("broken")) {
				failed = entry;
			}
		}
		assertThat(failed).isNotNull();
		assertThat(failed.get("lastError").isNull()).isFalse();
		assertThat(failed.get("lastJobCount").isNull()).isTrue();
		assertThat(failed.get("lastFetchedAt").isNull()).isFalse();
	}

	// --- Excluded ----------------------------------------------------------------------------------------------

	@Test
	void anExcludedCompanyIsNeverAddedQueuedOrAddedByHand() throws Exception {
		paste("https://jobs.lever.co/exampletech/123", "Java Developer", "Example Tech Pvt Ltd", "Kochi, Kerala");
		paste("https://www.linkedin.com/jobs/view/4012345678", "Java Backend Developer", "Example Tech",
				"Kochi, Kerala");

		assertThat(count("select count(*) from sourcing_watchlist_company")).isZero();
		assertThat(count("select count(*) from sourcing_watchlist_probe")).as("never probed").isZero();

		HttpResponse<String> manual = post("/api/sourcing/watchlist",
				"{\"url\":\"https://jobs.lever.co/exampletech\",\"company\":\"Example Tech\"}");
		assertProblem(manual, 409);
		assertThat(count("select count(*) from sourcing_watchlist_company")).isZero();
		assertThat(outbound.requested()).as("refused before any fetch").isEmpty();
	}

	// --- Guess -------------------------------------------------------------------------------------------------

	@Test
	void aCompanyWithNoBoardLinkIsProbedOnceAndItsBoardProposedThenConfirmed() throws Exception {
		paste("https://www.linkedin.com/jobs/view/4012345678", "Java Backend Developer", "Acme Labs", "Kochi, Kerala");
		assertThat(jdbc.queryForList("select company from sourcing_watchlist_probe where probed_at is null",
				String.class)).containsExactly("Acme Labs");
		assertThat(watchList().get("proposals")).as("nothing until the next full Run").isEmpty();
		outbound.respond(ASHBY_API + "acmelabs", 200, Fixtures.read("ashby/board.json"));
		outbound.respond(GREENHOUSE_API + "acmelabs/jobs?content=true", 404, "{}");
		outbound.respond(LEVER_API + "acme-labs?mode=json", 200, "[]");

		fullRun();

		assertThat(outbound.requested()).as("two tokens on all four ATSs")
			.contains(URI.create(GREENHOUSE_API + "acmelabs/jobs?content=true"),
					URI.create(LEVER_API + "acmelabs?mode=json"), URI.create(ASHBY_API + "acmelabs"),
					URI.create(WORKABLE_API + "acmelabs?details=true"),
					URI.create(GREENHOUSE_API + "acme-labs/jobs?content=true"),
					URI.create(LEVER_API + "acme-labs?mode=json"), URI.create(ASHBY_API + "acme-labs"),
					URI.create(WORKABLE_API + "acme-labs?details=true"));
		JsonNode proposal = single(watchList().get("proposals"));
		assertThat(proposal.get("company").asString()).isEqualTo("Acme Labs");
		assertThat(proposal.get("ats").asString()).isEqualTo("ASHBY");
		assertThat(proposal.get("boardToken").asString()).isEqualTo("acmelabs");
		assertThat(proposal.get("boardUrl").asString()).isEqualTo("https://jobs.ashbyhq.com/acmelabs");
		assertThat(proposal.get("lastJobCount").asInt()).isEqualTo(3);
		assertThat(proposal.get("origin").asString()).isEqualTo("NAME_GUESS");
		assertThat(watchList().get("active")).as("a proposal is not fetched by a Run").isEmpty();
		assertThat(count("select count(*) from sourcing_posting_source where source_name = 'ashby'")).isZero();
		assertThat(count("select count(*) from sourcing_watchlist_probe where probed_at is not null")).isEqualTo(1);

		// Probed once: the next Run does not ask again.
		int before = outbound.requested().size();
		fullRun();
		assertThat(outbound.requested().subList(before, outbound.requested().size()))
			.noneMatch(uri -> uri.toString().contains("acme"));

		HttpResponse<String> confirmed = post("/api/sourcing/watchlist/" + proposal.get("id").asString() + "/confirm",
				"");
		assertThat(confirmed.statusCode()).as(confirmed.body()).isEqualTo(200);
		assertThat(JSON.readTree(confirmed.body()).get("status").asString()).isEqualTo("ACTIVE");
		assertThat(single(watchList().get("active")).get("boardToken").asString()).isEqualTo("acmelabs");
		assertThat(watchList().get("proposals")).isEmpty();

		UUID run = fullRun();
		assertThat(runSource(run, "ashby")).as("its first fetch is a baseline")
			.containsEntry("new_postings", 3)
			.containsEntry("eligible", 0);
		assertProblem(post("/api/sourcing/watchlist/" + proposal.get("id").asString() + "/confirm", ""), 409);
	}

	@Test
	void aRejectedProposalIsNeverProposedOrAddedAgain() throws Exception {
		paste(null, "Java Backend Developer", "Acme Labs", "Kochi, Kerala");
		outbound.respond(ASHBY_API + "acmelabs", 200, Fixtures.read("ashby/board.json"));
		fullRun();
		String id = single(watchList().get("proposals")).get("id").asString();

		HttpResponse<String> rejected = post("/api/sourcing/watchlist/" + id + "/reject", "");

		assertThat(rejected.statusCode()).as(rejected.body()).isEqualTo(200);
		assertThat(JSON.readTree(rejected.body()).get("status").asString()).isEqualTo("REJECTED");
		assertThat(watchList().get("proposals")).isEmpty();
		paste("https://jobs.ashbyhq.com/acmelabs/86a60834-ba64-484d-9658-afa1bc97a957", "Java Developer",
				"Acme Labs", "Kochi, Kerala");
		assertThat(jdbc.queryForList("select status from sourcing_watchlist_company", String.class))
			.as("a pasted link on a rejected board leaves it rejected")
			.containsExactly("REJECTED");
		paste(null, "Java Developer", "Acme Labs Inc", "Bangalore");
		assertThat(count("select count(*) from sourcing_watchlist_probe")).as("queued once").isEqualTo(1);
		assertProblem(post("/api/sourcing/watchlist/" + id + "/reject", ""), 409);
		assertProblem(post("/api/sourcing/watchlist/" + UUID.randomUUID() + "/reject", ""), 404);
	}

	@Test
	void aPastedLinkOnAProposedBoardMakesItActive() throws Exception {
		paste(null, "Java Backend Developer", "Acme Labs", "Kochi, Kerala");
		outbound.respond(ASHBY_API + "acmelabs", 200, Fixtures.read("ashby/board.json"));
		fullRun();
		assertThat(single(watchList().get("proposals")).get("boardToken").asString()).isEqualTo("acmelabs");

		paste("https://jobs.ashbyhq.com/acmelabs/0f0e0d0c-aaaa-bbbb-cccc-000000000001", "Java Developer", "Acme Labs",
				"Kochi, Kerala");

		JsonNode entry = single(watchList().get("active"));
		assertThat(entry.get("boardToken").asString()).isEqualTo("acmelabs");
		assertThat(entry.get("status").asString()).isEqualTo("ACTIVE");
		assertThat(entry.get("origin").asString()).isEqualTo("APPLY_URL");
		assertThat(watchList().get("proposals")).isEmpty();
		UUID run = fullRun();
		assertThat(runSource(run, "ashby")).as("its first fetch is a baseline")
			.containsEntry("new_postings", 3)
			.containsEntry("eligible", 0)
			.containsEntry("error", null);
		assertThat(count("select count(*) from sourcing_source_baseline where source_key = 'ashby:acmelabs'"))
			.isEqualTo(1);
	}

	@Test
	void aRunProbesTheTenOldestQueuedCompaniesAndTheEleventhWaits() throws Exception {
		// Queued newest-last in reverse alphabetical order, so the oldest are not the first by name.
		List<String> names = List.of("Kappa", "Juliet", "India", "Hotel", "Golf", "Foxtrot", "Echo", "Delta",
				"Charlie", "Bravo", "Alpha");
		for (int i = 0; i < names.size(); i++) {
			clock.set(DAY_1.plus(Duration.ofMinutes(i)));
			paste(null, "Java Developer", names.get(i) + " Systems", "Kochi, Kerala");
		}
		assertThat(count("select count(*) from sourcing_watchlist_probe where probed_at is null")).isEqualTo(11);

		fullRun();

		assertThat(jdbc.queryForList("select company from sourcing_watchlist_probe where probed_at is not null"
				+ " order by queued_at", String.class))
			.containsExactlyElementsOf(names.subList(0, 10).stream().map(name -> name + " Systems").toList());
		assertThat(jdbc.queryForList("select company from sourcing_watchlist_probe where probed_at is null",
				String.class)).containsExactly("Alpha Systems");
		assertThat(outbound.requested()).noneMatch(uri -> uri.toString().contains("alpha"));
	}

	@Test
	void aQueuedCompanyThatGetsABoardBeforeTheRunIsNotProbed() throws Exception {
		paste(null, "Java Developer", "Beta Corp", "Kochi, Kerala");
		assertThat(count("select count(*) from sourcing_watchlist_probe where probed_at is null")).isEqualTo(1);
		paste("https://jobs.lever.co/betacorp/123", "Java Backend Developer", "Beta Corp", "Kochi, Kerala");
		outbound.respond(LEVER_API + "betacorp?mode=json", 200, "[]");

		fullRun();

		assertThat(outbound.requested()).filteredOn(uri -> uri.toString().contains("beta"))
			.as("only the active board's own fetch")
			.containsExactly(URI.create(LEVER_API + "betacorp?mode=json"));
		assertThat(watchList().get("proposals")).isEmpty();
		assertThat(count("select count(*) from sourcing_watchlist_company")).isEqualTo(1);
		assertThat(count("select count(*) from sourcing_watchlist_probe where probed_at is not null")).isEqualTo(1);
	}

	// --- Removed -----------------------------------------------------------------------------------------------

	@Test
	void aRemovedBoardStaysRemovedAndIsNotFetched() throws Exception {
		paste("https://boards.greenhouse.io/acme/jobs/123", "Java Backend Developer", "Acme Payments",
				"Kochi, Kerala");
		String id = single(watchList().get("active")).get("id").asString();

		HttpResponse<String> removed = delete("/api/sourcing/watchlist/" + id);

		assertThat(removed.statusCode()).as(removed.body()).isEqualTo(200);
		assertThat(watchList().get("active")).isEmpty();
		paste("https://job-boards.greenhouse.io/acme/jobs/456", "Java Developer", "Acme Payments", "Kochi, Kerala");
		assertThat(jdbc.queryForList("select status from sourcing_watchlist_company", String.class))
			.containsExactly("REMOVED");
		fullRun();
		assertThat(outbound.requested()).noneMatch(uri -> uri.toString().contains("greenhouse"));
		assertProblem(delete("/api/sourcing/watchlist/" + id), 409);
	}

	// --- Manual add --------------------------------------------------------------------------------------------

	@Test
	void aBoardThatDoesNotExistIsRefusedAndNothingStored() throws Exception {
		outbound.respond(LEVER_API + "nosuch?mode=json", 404, "{\"ok\":false,\"error\":\"Document not found\"}");

		HttpResponse<String> response = post("/api/sourcing/watchlist",
				"{\"url\":\"https://jobs.lever.co/nosuch\",\"company\":\"No Such Ltd\"}");

		assertProblem(response, 400);
		assertThat(JSON.readTree(response.body()).get("detail").asString()).contains("no Lever board 'nosuch'");
		assertThat(outbound.requested()).containsExactly(URI.create(LEVER_API + "nosuch?mode=json"));
		assertThat(count("select count(*) from sourcing_watchlist_company")).isZero();
	}

	@Test
	void theUserAddsABoardByAtsAndTokenAndReAddingARemovedOneMakesItsNextFetchABaseline() throws Exception {
		outbound.respond(WORKABLE_API + "huggingface?details=true", 200, Fixtures.read("workable/board.json"));

		HttpResponse<String> added = post("/api/sourcing/watchlist",
				"{\"company\":\"Hugging Face\",\"ats\":\"WORKABLE\",\"token\":\"HuggingFace\"}");

		assertThat(added.statusCode()).as(added.body()).isEqualTo(201);
		JsonNode entry = JSON.readTree(added.body());
		assertThat(entry.get("boardToken").asString()).isEqualTo("huggingface");
		assertThat(entry.get("origin").asString()).isEqualTo("USER");
		assertThat(entry.get("status").asString()).isEqualTo("ACTIVE");
		assertThat(entry.get("lastJobCount").asInt()).isEqualTo(3);
		HttpResponse<String> again = post("/api/sourcing/watchlist",
				"{\"url\":\"https://apply.workable.com/huggingface\"}");
		assertThat(again.statusCode()).as("already active").isEqualTo(200);
		assertThat(outbound.requested()).as("an active board is not fetched again").hasSize(1);

		fullRun();
		assertThat(count("select count(*) from sourcing_source_baseline where source_key = 'workable:huggingface'"))
			.isEqualTo(1);
		delete("/api/sourcing/watchlist/" + entry.get("id").asString());
		HttpResponse<String> readded = post("/api/sourcing/watchlist",
				"{\"url\":\"https://apply.workable.com/huggingface/j/81B46579FE\"}");
		assertThat(readded.statusCode()).as(readded.body()).isEqualTo(201);
		assertThat(JSON.readTree(readded.body()).get("status").asString()).isEqualTo("ACTIVE");
		assertThat(JSON.readTree(readded.body()).get("company").asString()).as("the name it had").isEqualTo("Hugging Face");
		assertThat(count("select count(*) from sourcing_source_baseline where source_key = 'workable:huggingface'"))
			.as("its next fetch is a baseline again").isZero();

		assertProblem(post("/api/sourcing/watchlist", "{\"url\":\"https://careers.acme.com/jobs\"}"), 400);
		assertProblem(post("/api/sourcing/watchlist", "{\"ats\":\"LEVER\",\"token\":\"acme\"}"), 400);
		assertProblem(post("/api/sourcing/watchlist", "{\"company\":\"Acme\",\"ats\":\"LEVER\",\"token\":\"a b\"}"),
				400);
		assertProblem(post("/api/sourcing/watchlist", "{\"company\":\"Acme\"}"), 400);
	}

	@Test
	void aLinkOnlyAddOfABoardNotOnTheListNeedsACompanyAndStoresNothing() throws Exception {
		outbound.respond(LEVER_API + "exampletech?mode=json", 200, "[]");

		HttpResponse<String> response = post("/api/sourcing/watchlist", "{\"url\":\"https://jobs.lever.co/exampletech\"}");

		assertProblem(response, 400);
		assertThat(JSON.readTree(response.body()).get("detail").asString()).isEqualTo("The company is required.");
		assertThat(outbound.requested()).as("refused before any fetch").isEmpty();
		assertThat(count("select count(*) from sourcing_watchlist_company")).isZero();
	}

	// --- Merge -------------------------------------------------------------------------------------------------

	@Test
	void aBoardJobMatchingAPastedPostingWithoutADescriptionIsCreditedAndAttachesIt() throws Exception {
		UUID pasted = paste("https://boards.greenhouse.io/acme/jobs/9", "Java Backend Developer", "Acme Payments",
				"Kochi, Kerala");
		awaitNoRun();
		jdbc.update("update sourcing_posting set description = null, stage = 'PRELIM_SCORED', drop_reason = null"
				+ " where id = ?", pasted);
		ObjectNode job = job("acme", 9, "Java Backend Developer", "Kochi, Kerala");
		job.put("content", "&lt;p&gt;Build Java services at Acme.&lt;/p&gt;");
		serveGreenhouse("acme", board(job));

		fullRun();

		assertThat(jdbc.queryForList("select source_name from sourcing_posting_source where posting_id = ?"
				+ " order by source_name", String.class, pasted)).containsExactly("greenhouse", "paste");
		assertThat(jdbc.queryForObject("select description from sourcing_posting where id = ?", String.class, pasted))
			.isEqualTo("Build Java services at Acme.");
		assertThat(count("select count(*) from sourcing_posting")).isEqualTo(1);
	}

	// --- Helpers -----------------------------------------------------------------------------------------------

	private void addByUrl(String url, String company, String body) throws Exception {
		BoardUrls.Board board = BoardUrls.parse(url).orElseThrow();
		String api = switch (board.ats()) {
			case GREENHOUSE -> GREENHOUSE_API + board.token() + "/jobs?content=true";
			case LEVER -> LEVER_API + board.token() + "?mode=json";
			case ASHBY -> ASHBY_API + board.token();
			case WORKABLE -> WORKABLE_API + board.token() + "?details=true";
		};
		outbound.respond(api, 200, body);
		ObjectNode request = JSON.createObjectNode();
		request.put("url", url);
		request.put("company", company);
		HttpResponse<String> response = post("/api/sourcing/watchlist", request.toString());
		assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
	}

	private static String leverJob(String token, String id, String title, long createdAt) {
		ObjectNode job = JSON.createObjectNode();
		job.put("id", id);
		job.put("text", title);
		job.put("hostedUrl", "https://jobs.lever.co/" + token + "/" + id);
		job.put("createdAt", createdAt);
		job.put("workplaceType", "onsite");
		job.putObject("categories").put("location", "Kochi, Kerala");
		job.put("description", "<p>Java and Spring Boot.</p>");
		return job.toString();
	}

	private void serveGreenhouse(String token, String body) {
		outbound.respond(GREENHOUSE_API + token + "/jobs?content=true", 200, body);
	}

	/** A Greenhouse board of Java jobs in Kochi with these ids. */
	private static String jobs(String token, int... ids) {
		ObjectNode[] jobs = new ObjectNode[ids.length];
		for (int i = 0; i < ids.length; i++) {
			jobs[i] = job(token, ids[i], "Java Developer " + ids[i], "Kochi, Kerala");
		}
		return board(jobs);
	}

	private static ObjectNode job(String token, int id, String title, String location) {
		ObjectNode job = JSON.createObjectNode();
		job.put("id", id);
		job.put("title", title);
		job.put("absolute_url", "https://job-boards.greenhouse.io/" + token + "/jobs/" + id);
		job.put("updated_at", "2026-11-01T10:00:00-04:00");
		job.putObject("location").put("name", location);
		job.put("content", "&lt;p&gt;Java and Spring Boot.&lt;/p&gt;");
		return job;
	}

	private static String board(ObjectNode... jobs) {
		ObjectNode root = JSON.createObjectNode();
		ArrayNode array = root.putArray("jobs");
		for (ObjectNode job : jobs) {
			array.add(job);
		}
		root.putObject("meta").put("total", jobs.length);
		return root.toString();
	}

	/** Pastes a job and waits for its targeted Run; returns the posting id. */
	private UUID paste(String url, String title, String company, String location) throws Exception {
		ObjectNode body = JSON.createObjectNode();
		body.put("url", url);
		body.put("title", title);
		body.put("company", company);
		body.put("location", location);
		body.put("description", DESCRIPTION);
		HttpResponse<String> response = post("/api/postings/intake", body.toString());
		assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
		JsonNode answer = JSON.readTree(response.body());
		// The targeted Run's row may not exist yet when the answer arrives: wait for that Run itself to finish.
		JsonNode runId = answer.get("runId");
		if (runId != null && !runId.isNull()) {
			UUID run = UUID.fromString(runId.asString());
			await("the paste's targeted Run to finish",
					() -> count("select count(*) from pipeline_run where id = ? and status <> 'RUNNING'", run) == 1);
		}
		awaitNoRun();
		return UUID.fromString(answer.get("postingId").asString());
	}

	/** Starts a full Run at the clock's time and waits for it to finish. */
	private UUID fullRun() throws Exception {
		awaitNoRun();
		HttpResponse<String> response = post("/api/runs", "");
		assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
		UUID run = UUID.fromString(JSON.readTree(response.body()).get("id").asString());
		await("the full Run to finish",
				() -> count("select count(*) from pipeline_run where id = ? and status <> 'RUNNING'", run) == 1);
		return run;
	}

	private void awaitNoRun() {
		await("every Run to finish", () -> count("select count(*) from pipeline_run where status = 'RUNNING'") == 0);
	}

	private Map<String, Object> runSource(UUID run, String source) {
		return jdbc.queryForMap("select fetched, new_postings, eligible, error from pipeline_run_source"
				+ " where run_id = ? and source_name = ?", run, source);
	}

	private JsonNode watchList() throws Exception {
		HttpResponse<String> response = client.send(HttpRequest.newBuilder(uri("/api/sourcing/watchlist")).GET().build(),
				HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private static JsonNode single(JsonNode array) {
		assertThat(array.isArray()).isTrue();
		assertThat(array).hasSize(1);
		return array.get(0);
	}

	private static void assertProblem(HttpResponse<String> response, int status) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("application/problem+json"));
	}

	private int count(String sql, Object... args) {
		Integer count = jdbc.queryForObject(sql, Integer.class, args);
		return count == null ? 0 : count;
	}

	private HttpResponse<String> post(String path, String body) throws IOException, InterruptedException {
		return client.send(HttpRequest.newBuilder(uri(path))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body))
			.build(), HttpResponse.BodyHandlers.ofString());
	}

	private HttpResponse<String> delete(String path) throws IOException, InterruptedException {
		return client.send(HttpRequest.newBuilder(uri(path)).DELETE().build(), HttpResponse.BodyHandlers.ofString());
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
				Thread.sleep(50);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
				throw new AssertionError(ex);
			}
		}
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class FakesConfig {

		@Bean
		@Primary
		SettableClock settableClock() {
			return new SettableClock(DAY_1);
		}

		@Bean
		@Primary
		SwitchableHttp switchableHttp() {
			return new SwitchableHttp();
		}

		/** Overrides the components of the same names: no pause between requests to the fake. */
		@Bean
		HimalayasJobSource himalayasJobSource(SwitchableHttp http) {
			return HimalayasTestSources.withoutRequestGap(http);
		}

		@Bean
		InfoparkJobSource infoparkJobSource(SwitchableHttp http) {
			return InfoparkTestSources.withoutRequestGap(http);
		}

		@Bean
		GreenhouseJobSource greenhouseJobSource(SwitchableHttp http) {
			return AtsTestSources.greenhouse(http);
		}

		@Bean
		LeverJobSource leverJobSource(SwitchableHttp http) {
			return AtsTestSources.lever(http);
		}

		@Bean
		AshbyJobSource ashbyJobSource(SwitchableHttp http) {
			return AtsTestSources.ashby(http);
		}

		@Bean
		WorkableJobSource workableJobSource(SwitchableHttp http) {
			return AtsTestSources.workable(http);
		}

		@Bean
		NameGuessProbe nameGuessProbe(WatchListStore store, ExcludedCompanies excluded, AtsSources sources,
				Clock clock) {
			return new NameGuessProbe(store, excluded, sources, clock, Duration.ZERO);
		}

	}

}

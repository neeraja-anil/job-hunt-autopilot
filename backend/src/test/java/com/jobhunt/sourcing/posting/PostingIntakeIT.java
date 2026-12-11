package com.jobhunt.sourcing.posting;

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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.pipeline.RunTrigger;
import com.jobhunt.pipeline.Runs;
import com.jobhunt.platform.SettableClock;
import com.jobhunt.platform.http.FakeOutboundHttp;
import com.jobhunt.platform.http.SwitchableHttp;
import com.jobhunt.sourcing.CollectionReport;
import com.jobhunt.sourcing.PostingCollector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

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
 * Paste a posting or attach a description (story 12) end to end through the HTTP API: real server, real Postgres,
 * the real targeted Runs with the free keyword scorer and free drafts (the test key is blank), a fixed platform clock,
 * a collector that collects nothing and an {@code OutboundHttp} fake that records every request, which must stay
 * empty. Covers every row of the story's I/O matrix; each paste or attach that starts a Run awaits it.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, PostingIntakeIT.FakesConfig.class })
class PostingIntakeIT {

	/** 2026-11-05 08:30 IST. */
	static final Instant NOW = Instant.parse("2026-11-05T03:00:00Z");

	private static final Duration WAIT = Duration.ofSeconds(60);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final String LINKEDIN_URL = "https://www.linkedin.com/jobs/view/4012345678?trk=x";

	/** Scores 100 with the keyword engine; names a contact email. */
	private static final String DESCRIPTION = """
			We are hiring a Java Backend Developer in Kochi.

			You will build microservices with Java 17, Spring Boot, Kafka, PostgreSQL and Docker.
			3+ years of experience required.

			Send your resume to careers@acme-payments.io.""";

	/** Scores below the full threshold with the keyword engine (a generic title, no skills, too much experience). */
	private static final String WEAK_DESCRIPTION = "We need someone for our office. 12+ years of experience in sales.";

	private final HttpClient client = HttpClient.newHttpClient();

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private SettableClock clock;

	@Autowired
	private SwitchableHttp http;

	@Autowired
	private SwitchableRuns runs;

	@Autowired
	private HeldCollector collector;

	private FakeOutboundHttp outbound;

	@BeforeEach
	void startEmpty() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, contacts_contact,"
				+ " contacts_posting_state, contacts_suppressed_value, scoring_score, sourcing_posting_contact,"
				+ " sourcing_posting_source, sourcing_posting");
		clock.set(NOW);
		outbound = new FakeOutboundHttp();
		http.use(outbound);
		runs.failWith(null);
		collector.release();
	}

	@AfterEach
	void madeNoOutboundRequestAndLeftNoRunActive() {
		await("every Run to finish", () -> count("select count(*) from pipeline_run where status = 'RUNNING'") == 0);
		assertThat(outbound.requested()).as("intake never fetches, whatever the URL (AD-9)").isEmpty();
	}

	// --- New ---------------------------------------------------------------------------------------------------

	@Test
	void aNewPasteWithAUrlIsScoredItsContactFoundAndDraftedInATargetedRun() throws Exception {
		JsonNode answer = paste(LINKEDIN_URL, "Java Backend Developer", "Acme Payments", "Kochi, Kerala", "HYBRID",
				"8–12 LPA", DESCRIPTION);

		assertThat(answer.get("outcome").asString()).isEqualTo("CREATED");
		assertThat(answer.get("stage").asString()).isEqualTo("NEW");
		UUID posting = id(answer, "postingId");
		UUID run = awaitRun(answer);

		assertThat(jdbc.queryForMap("select trigger, kind, status from pipeline_run where id = ?", run))
			.containsEntry("trigger", "PASTE")
			.containsEntry("kind", "TARGETED")
			.containsEntry("status", "SUCCESS");
		assertThat(stage(posting)).as("scored, contacts found, drafted").containsExactly("DRAFTED", null);
		assertThat(jdbc.queryForList("select email from contacts_contact where posting_id = ?", String.class, posting))
			.containsExactly("careers@acme-payments.io");
		assertThat(jdbc.queryForObject("select generated_body from drafting_draft where posting_id = ?", String.class,
				posting))
			.as("the paste names the site it was copied from")
			.contains("Java Backend Developer opening at Acme Payments (posted on LinkedIn)");
		Map<String, Object> row = jdbc.queryForMap("""
				select url, apply_url, first_seen_at, posted_at, work_mode, location, salary_text, description
				from sourcing_posting where id = ?""", posting);
		assertThat(row).containsEntry("url", LINKEDIN_URL)
			.containsEntry("apply_url", LINKEDIN_URL)
			.containsEntry("work_mode", "HYBRID")
			.containsEntry("location", "Kochi, Kerala")
			.containsEntry("salary_text", "8–12 LPA")
			.containsEntry("description", DESCRIPTION)
			.containsEntry("posted_at", null);
		assertThat(((Timestamp) row.get("first_seen_at")).toInstant()).isEqualTo(NOW);
		assertThat(jdbc.queryForMap("select source_name, source_url, external_id from sourcing_posting_source"
				+ " where posting_id = ?", posting))
			.containsEntry("source_name", "paste")
			.containsEntry("source_url", LINKEDIN_URL)
			.containsEntry("external_id", PostingIntakeService.sha256("https://www.linkedin.com/jobs/view/4012345678"));

		JsonNode detail = detail(posting);
		assertThat(detail.get("applyUrl").asString()).isEqualTo(LINKEDIN_URL);
		JsonNode credit = detail.get("posting").get("credits").get(0);
		assertThat(credit.get("sourceName").asString()).isEqualTo("paste");
		assertThat(credit.get("sourceUrl").asString()).isEqualTo(LINKEDIN_URL);
		assertThat(credit.get("site").asString()).as("Added by you from LinkedIn").isEqualTo("LinkedIn");
		assertThat(detail.get("posting").get("score").asInt()).isGreaterThanOrEqualTo(60);
		assertThat(detail.get("posting").get("scoreKind").asString()).isEqualTo("FULL");
		assertThat(detail.get("runActive").asBoolean()).isFalse();
		assertThat(ids(list("today"))).as("listed in Today").containsExactly(posting);
	}

	@Test
	void anOldJobIsStillNewBecausePasteIsExemptFromThe24hRule() throws Exception {
		JsonNode answer = paste("https://careers.example.com/jobs/77", "Java Developer", "Old Co", "Bangalore",
				"ONSITE", null, "Posted 3 weeks ago.\n" + DESCRIPTION);

		assertThat(answer.get("outcome").asString()).isEqualTo("CREATED");
		assertThat(answer.get("stage").asString()).isEqualTo("NEW");
		UUID posting = id(answer, "postingId");
		awaitRun(answer);

		assertThat(stage(posting).getFirst()).isEqualTo("DRAFTED");
		assertThat(count("select count(*) from scoring_score where posting_id = ? and kind = 'FULL'", posting)).isOne();
		JsonNode credit = detail(posting).get("posting").get("credits").get(0);
		assertThat(credit.get("site").isNull()).as("not an assisted site: Added by you").isTrue();
		assertThat(generatedBody(posting)).as("not an assisted site: none named").doesNotContain("(posted on");
	}

	@Test
	void twoIdenticalPastesAtOnceStoreOnePosting() throws Exception {
		int rounds = 5;
		for (int round = 0; round < rounds; round++) {
			String body = pasteJson("https://careers.example.com/jobs/" + round, "Java Developer " + round, "Race Co",
					"Kochi", null, null, DESCRIPTION);
			CyclicBarrier start = new CyclicBarrier(2);
			List<Future<HttpResponse<String>>> answers = new ArrayList<>();
			try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
				for (int i = 0; i < 2; i++) {
					answers.add(pool.submit(() -> {
						start.await();
						return post("/api/postings/intake", body);
					}));
				}
			}
			List<String> outcomes = new ArrayList<>();
			Set<String> postings = new HashSet<>();
			for (Future<HttpResponse<String>> answer : answers) {
				HttpResponse<String> response = answer.get();
				assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
				JsonNode json = JSON.readTree(response.body());
				outcomes.add(json.get("outcome").asString());
				postings.add(json.get("postingId").asString());
				if (!json.get("runId").isNull()) {
					awaitRun(json);
				}
			}
			assertThat(outcomes).containsExactlyInAnyOrder("CREATED", "ALREADY_SEEN");
			assertThat(postings).as("the same posting").hasSize(1);
		}
		assertThat(count("select count(*) from sourcing_posting")).isEqualTo(rounds);
		assertThat(count("select count(*) from sourcing_posting_source where source_name = 'paste'")).isEqualTo(rounds);
	}

	@Test
	void anAlreadySeenPostingThatWasDroppedCarriesItsStageAndReason() throws Exception {
		JsonNode first = paste(LINKEDIN_URL, "Java Backend Developer", "Acme Payments", "Kochi, Kerala", null, null,
				DESCRIPTION);
		awaitRun(first);
		UUID posting = id(first, "postingId");
		assertThat(post("/api/postings/" + posting + "/dismiss", "{\"seen\":\"DRAFTED\"}").statusCode())
			.isEqualTo(204);

		JsonNode again = paste(LINKEDIN_URL, "Java Backend Developer", "Acme Payments", "Kochi, Kerala", null, null,
				DESCRIPTION);

		assertThat(again.get("outcome").asString()).isEqualTo("ALREADY_SEEN");
		assertThat(id(again, "postingId")).isEqualTo(posting);
		assertThat(again.get("stage").asString()).isEqualTo("DROPPED");
		assertThat(again.get("dropReason").asString()).isEqualTo("USER_DISMISSED");
		assertThat(again.get("runId").isNull()).isTrue();
	}

	@Test
	void theDetailSaysWhetherARunIsExecuting() throws Exception {
		UUID posting = posting("Java Developer", "Other Co", "Kochi", "SCORED", null, DESCRIPTION, "himalayas",
				"https://himalayas.app/jobs/8");
		assertThat(detail(posting).get("runActive").asBoolean()).isFalse();

		collector.hold();
		UUID run = runs.startFull(RunTrigger.MANUAL).orElseThrow();
		try {
			collector.awaitHeld();
			assertThat(detail(posting).get("runActive").asBoolean()).as("while the Run executes").isTrue();
		}
		finally {
			collector.release();
		}
		awaitRun(run.toString());
		assertThat(detail(posting).get("runActive").asBoolean()).isFalse();
	}

	@Test
	void theSameUrlAgainWithOtherTrackingParametersIsAlreadySeen() throws Exception {
		JsonNode first = paste(LINKEDIN_URL + "&utm_source=alert", "Java Backend Developer", "Acme Payments",
				"Kochi, Kerala", null, null, DESCRIPTION);
		awaitRun(first);

		JsonNode again = paste("https://WWW.linkedin.com/jobs/view/4012345678/?utm_source=search#top",
				"Java Backend Developer (copy)", "Acme", null, null, null, "Something else entirely.");

		assertThat(again.get("outcome").asString()).isEqualTo("ALREADY_SEEN");
		assertThat(id(again, "postingId")).isEqualTo(id(first, "postingId"));
		assertThat(again.get("runId").isNull()).as("nothing to do").isTrue();
		assertThat(again.get("stage").asString()).isEqualTo("DRAFTED");
		assertThat(count("select count(*) from sourcing_posting")).isOne();
		assertThat(count("select count(*) from sourcing_posting_source")).isOne();
		assertThat(count("select count(*) from pipeline_run")).isOne();
	}

	@Test
	void aTextOnlyPasteIsKeyedByItsTextAndHasNoLinks() throws Exception {
		JsonNode answer = paste(null, "Java Backend Developer", "Textonly Labs", null, "REMOTE", null, DESCRIPTION);

		assertThat(answer.get("outcome").asString()).isEqualTo("CREATED");
		UUID posting = id(answer, "postingId");
		awaitRun(answer);

		assertThat(jdbc.queryForMap("select url, apply_url, location from sourcing_posting where id = ?", posting))
			.containsEntry("url", null)
			.containsEntry("apply_url", null)
			.containsEntry("location", "");
		assertThat(jdbc.queryForMap("select source_url, external_id from sourcing_posting_source where posting_id = ?",
				posting))
			.containsEntry("source_url", null)
			.containsEntry("external_id", PostingIntakeService.sha256(
					"textonly labs\njava backend developer\n" + PastedText.identity(DESCRIPTION)));
		JsonNode detail = detail(posting);
		assertThat(detail.get("applyUrl").isNull()).as("no Apply link").isTrue();
		JsonNode credit = detail.get("posting").get("credits").get(0);
		assertThat(credit.get("sourceName").asString()).isEqualTo("paste");
		assertThat(credit.get("sourceUrl").isNull()).as("no credit link").isTrue();
		assertThat(stage(posting).getFirst()).isEqualTo("DRAFTED");
		assertThat(generatedBody(posting)).as("no site to name").doesNotContain("(posted on");
	}

	@Test
	void twoTextOnlyPastesSharingADescriptionButNotATitleAreTwoPostings() throws Exception {
		JsonNode java = paste(null, "Java Backend Developer", "Textonly Labs", null, null, null, DESCRIPTION);
		awaitRun(java);
		JsonNode react = paste(null, "React Developer", "Textonly Labs", null, null, null, DESCRIPTION);
		awaitRun(react);

		assertThat(java.get("outcome").asString()).isEqualTo("CREATED");
		assertThat(react.get("outcome").asString()).isEqualTo("CREATED");
		assertThat(id(react, "postingId")).isNotEqualTo(id(java, "postingId"));
		assertThat(count("select count(*) from sourcing_posting")).isEqualTo(2);
	}

	@Test
	void theSameTextAgainWithOtherSpacingIsAlreadySeen() throws Exception {
		JsonNode first = paste("", "Java Backend Developer", "Textonly Labs", null, null, null, DESCRIPTION);
		awaitRun(first);

		String respaced = "  " + DESCRIPTION.toUpperCase().replace("\n\n", "\n").replace(" ", "   \t") + "\r\n\r\n";
		JsonNode again = paste(null, "Java Backend Developer", "Textonly Labs", null, null, null, respaced);

		assertThat(again.get("outcome").asString()).isEqualTo("ALREADY_SEEN");
		assertThat(id(again, "postingId")).isEqualTo(id(first, "postingId"));
		assertThat(count("select count(*) from sourcing_posting")).isOne();
	}

	// --- Duplicates ----------------------------------------------------------------------------------------------

	@Test
	void aDuplicateOfACollectedPostingIsAlreadyListedAndCreditedToIt() throws Exception {
		UUID infopark = posting("Java Backend Developer", "Nuvento Pvt Ltd", "Kochi, Kerala", "DRAFTED", null,
				DESCRIPTION, "infopark", "https://infopark.in/company-jobs/details/26540");

		JsonNode answer = paste(LINKEDIN_URL, "Java Backend Developer", "Nuvento", "Kochi, Kerala", "ONSITE", null,
				DESCRIPTION);

		assertThat(answer.get("outcome").asString()).isEqualTo("ALREADY_LISTED");
		assertThat(id(answer, "postingId")).isEqualTo(infopark);
		assertThat(answer.get("stage").asString()).isEqualTo("DRAFTED");
		assertThat(answer.get("runId").isNull()).isTrue();
		assertThat(stage(infopark)).containsExactly("DRAFTED", null);
		assertThat(count("select count(*) from sourcing_posting")).isOne();
		assertThat(credits(detail(infopark))).containsExactly(
				"infopark https://infopark.in/company-jobs/details/26540 null", "paste " + LINKEDIN_URL + " LinkedIn");
		assertThat(count("select count(*) from pipeline_run")).as("no Run").isZero();
	}

	@Test
	void aPasteNamingNoLocationMatchesTheCollectedCopyOnCompanyAndTitle() throws Exception {
		UUID older = posting("Java Backend Developer", "Nuvento Pvt Ltd", "Technopark, Trivandrum", "DRAFTED", null,
				DESCRIPTION, "himalayas", "https://himalayas.app/jobs/9");
		jdbc.update("update sourcing_posting set first_seen_at = ? where id = ?",
				Timestamp.from(NOW.minus(Duration.ofDays(3))), older);
		UUID infopark = posting("Java Backend Developer", "Nuvento Pvt Ltd", "Infopark, Kochi", "DRAFTED", null,
				DESCRIPTION, "infopark", "https://infopark.in/company-jobs/details/26541");

		JsonNode answer = paste(null, "Java Backend Developer", "Nuvento", " ", null, null, DESCRIPTION);

		assertThat(answer.get("outcome").asString()).isEqualTo("ALREADY_LISTED");
		assertThat(id(answer, "postingId")).as("the newest first seen").isEqualTo(infopark);
		assertThat(count("select count(*) from sourcing_posting")).isEqualTo(2);
		assertThat(credits(detail(infopark))).last().isEqualTo("paste null null");
	}

	@Test
	void aDuplicateOfANewPostingWithADescriptionIsAlreadyListedWithNoRun() throws Exception {
		UUID waiting = posting("Java Backend Developer", "Nuvento Pvt Ltd", "Kochi, Kerala", "NEW", null, DESCRIPTION,
				"himalayas", "https://himalayas.app/jobs/10");

		JsonNode answer = paste(null, "Java Backend Developer", "Nuvento", "Kochi, Kerala", null, null,
				"Another description.");

		assertThat(answer.get("outcome").asString()).isEqualTo("ALREADY_LISTED");
		assertThat(id(answer, "postingId")).isEqualTo(waiting);
		assertThat(answer.get("runId").isNull()).isTrue();
		assertThat(count("select count(*) from pipeline_run")).as("no Run row").isZero();
		assertThat(jdbc.queryForObject("select description from sourcing_posting where id = ?", String.class, waiting))
			.isEqualTo(DESCRIPTION);
	}

	@Test
	void aDuplicateOfANewPostingWithNoDescriptionGetsItAndARun() throws Exception {
		UUID waiting = posting("Java Backend Developer", "Nuvento Pvt Ltd", "Kochi, Kerala", "NEW", null, null,
				"himalayas", "https://himalayas.app/jobs/11");

		JsonNode answer = paste(null, "Java Backend Developer", "Nuvento", "Kochi, Kerala", null, null, DESCRIPTION);

		assertThat(answer.get("outcome").asString()).isEqualTo("UPDATED");
		assertThat(id(answer, "postingId")).isEqualTo(waiting);
		awaitRun(answer);
		assertThat(jdbc.queryForObject("select description from sourcing_posting where id = ?", String.class, waiting))
			.isEqualTo(DESCRIPTION);
		assertThat(stage(waiting).getFirst()).isEqualTo("DRAFTED");
	}

	@Test
	void aDuplicateOfADroppedPostingIsSeenEarlierWithTheReasonAndCanBeRestored() throws Exception {
		UUID dropped = posting("Java Backend Developer", "Nuvento Pvt Ltd", "Kochi, Kerala", "DROPPED",
				"BELOW_THRESHOLD", DESCRIPTION, "himalayas", "https://himalayas.app/jobs/1");
		score(dropped, "FULL", 41);

		JsonNode answer = paste(null, "Java Backend Developer", "Nuvento", "Kochi, Kerala", null, null, DESCRIPTION);

		assertThat(answer.get("outcome").asString()).isEqualTo("SEEN_EARLIER");
		assertThat(id(answer, "postingId")).isEqualTo(dropped);
		assertThat(answer.get("stage").asString()).isEqualTo("DROPPED");
		assertThat(answer.get("dropReason").asString()).isEqualTo("BELOW_THRESHOLD");
		assertThat(answer.get("runId").isNull()).isTrue();
		assertThat(stage(dropped)).as("still dropped").containsExactly("DROPPED", "BELOW_THRESHOLD");
		assertThat(credits(detail(dropped))).hasSize(2).last().isEqualTo("paste null null");

		HttpResponse<String> restore = post("/api/postings/" + dropped + "/restore", "");
		assertThat(restore.statusCode()).as("Restore is the story 7 path").isEqualTo(202);
		awaitRun(JSON.readTree(restore.body()).get("id").asString());
		assertThat(stage(dropped).getFirst()).isEqualTo("DRAFTED");
	}

	@Test
	void aDuplicateOfAPreliminaryPostingWithNoDescriptionFillsItAndScoresItInFull() throws Exception {
		UUID prelim = posting("Java Backend Developer", "Nuvento Pvt Ltd", "Kochi, Kerala", "PRELIM_SCORED", null,
				null, "himalayas", "https://himalayas.app/jobs/2");
		score(prelim, "PRELIM", 80);

		JsonNode answer = paste("https://www.naukri.com/job-listings-java-backend-developer-nuvento-123",
				"Java Backend Developer", "Nuvento", "Kochi, Kerala", null, null, DESCRIPTION);

		assertThat(answer.get("outcome").asString()).isEqualTo("UPDATED");
		assertThat(id(answer, "postingId")).isEqualTo(prelim);
		assertThat(answer.get("stage").asString()).isEqualTo("NEW");
		UUID run = awaitRun(answer);

		assertThat(jdbc.queryForObject("select trigger from pipeline_run where id = ?", String.class, run))
			.isEqualTo("PASTE");
		assertThat(jdbc.queryForObject("select description from sourcing_posting where id = ?", String.class, prelim))
			.isEqualTo(DESCRIPTION);
		assertThat(stage(prelim).getFirst()).as("full score, contacts, draft").isEqualTo("DRAFTED");
		JsonNode detail = detail(prelim);
		assertThat(detail.get("posting").get("scoreKind").asString()).isEqualTo("FULL");
		assertThat(credits(detail)).last().asString().startsWith("paste https://www.naukri.com/").endsWith(" Naukri");
	}

	// --- Attach --------------------------------------------------------------------------------------------------

	@Test
	void attachingADescriptionToAPreliminaryPostingScoresItInFull() throws Exception {
		UUID prelim = posting("Java Backend Developer", "Nuvento Pvt Ltd", "Kochi, Kerala", "PRELIM_SCORED", null,
				null, "himalayas", "https://himalayas.app/jobs/3");
		score(prelim, "PRELIM", 80);

		HttpResponse<String> response = post("/api/postings/" + prelim + "/description",
				json("description", "<p>" + DESCRIPTION.replace("\n\n", "</p><p>") + "</p>"));

		assertThat(response.statusCode()).isEqualTo(202);
		JsonNode answer = JSON.readTree(response.body());
		assertThat(answer.get("outcome").asString()).isEqualTo("UPDATED");
		assertThat(id(answer, "postingId")).isEqualTo(prelim);
		assertThat(answer.get("stage").asString()).isEqualTo("NEW");
		UUID run = awaitRun(answer);

		assertThat(jdbc.queryForObject("select trigger from pipeline_run where id = ?", String.class, run))
			.isEqualTo("ATTACH");
		assertThat(jdbc.queryForObject("select description from sourcing_posting where id = ?", String.class, prelim))
			.as("HTML stripped").doesNotContain("<p>").contains("3+ years of experience required.");
		assertThat(stage(prelim).getFirst()).isEqualTo("DRAFTED");
		assertThat(detail(prelim).get("posting").get("scoreKind").asString()).isEqualTo("FULL");
	}

	@Test
	void attachingStartsTheAttemptsOver() throws Exception {
		UUID prelim = posting("Java Backend Developer", "Nuvento Pvt Ltd", "Kochi, Kerala", "PRELIM_SCORED", null,
				null, "himalayas", "https://himalayas.app/jobs/12");
		jdbc.update("update sourcing_posting set attempts = 2, last_error = 'boom' where id = ?", prelim);
		runs.failWith(new IllegalStateException("The pipeline is shutting down"));

		HttpResponse<String> response = post("/api/postings/" + prelim + "/description",
				json("description", DESCRIPTION));

		assertThat(response.statusCode()).isEqualTo(202);
		assertThat(JSON.readTree(response.body()).get("runId").isNull()).isTrue();
		assertThat(jdbc.queryForMap("select stage, attempts, last_error from sourcing_posting where id = ?", prelim))
			.containsEntry("stage", "NEW")
			.containsEntry("attempts", 0)
			.containsEntry("last_error", null);
	}

	@Test
	void attachingADescriptionThatScoresBelowTheThresholdDropsThePosting() throws Exception {
		UUID prelim = posting("Software Engineer", "Nuvento Pvt Ltd", "Kochi, Kerala", "PRELIM_SCORED", null, null,
				"himalayas", "https://himalayas.app/jobs/4");
		score(prelim, "PRELIM", 45);

		HttpResponse<String> response = post("/api/postings/" + prelim + "/description",
				json("description", WEAK_DESCRIPTION));

		assertThat(response.statusCode()).isEqualTo(202);
		awaitRun(JSON.readTree(response.body()));
		assertThat(stage(prelim)).as("dropped by the full score").containsExactly("DROPPED", "BELOW_THRESHOLD");
	}

	@Test
	void attachingTwiceOrToAPostingThatIsNotPreliminaryIs409() throws Exception {
		UUID prelim = posting("Java Backend Developer", "Nuvento Pvt Ltd", "Kochi, Kerala", "PRELIM_SCORED", null,
				null, "himalayas", "https://himalayas.app/jobs/5");
		score(prelim, "PRELIM", 80);
		HttpResponse<String> first = post("/api/postings/" + prelim + "/description", json("description", DESCRIPTION));
		assertThat(first.statusCode()).isEqualTo(202);
		awaitRun(JSON.readTree(first.body()));

		assertProblem(post("/api/postings/" + prelim + "/description", json("description", "Another description")),
				409);
		assertThat(jdbc.queryForObject("select description from sourcing_posting where id = ?", String.class, prelim))
			.isEqualTo(DESCRIPTION);

		UUID scored = posting("Java Developer", "Other Co", "Kochi", "SCORED", null, DESCRIPTION, "himalayas",
				"https://himalayas.app/jobs/6");
		assertProblem(post("/api/postings/" + scored + "/description", json("description", "More")), 409);
		UUID newWithout = posting("Kotlin Developer", "Other Co", "Kochi", "NEW", null, null, "himalayas",
				"https://himalayas.app/jobs/7");
		assertProblem(post("/api/postings/" + newWithout + "/description", json("description", "More")), 409);
		assertThat(jdbc.queryForObject("select description from sourcing_posting where id = ?", String.class,
				newWithout))
			.as("unchanged")
			.isNull();
		assertProblem(post("/api/postings/" + UUID.randomUUID() + "/description", json("description", "More")), 404);
		assertProblem(post("/api/postings/" + prelim + "/description", json("description", "  ")), 400);
		assertThat(count("select count(*) from pipeline_run")).as("only the first attach started a Run").isOne();
	}

	// --- Refused -------------------------------------------------------------------------------------------------

	@Test
	void missingFieldsAreRefusedWith400() throws Exception {
		assertProblem(post("/api/postings/intake", pasteJson(LINKEDIN_URL, null, "Acme", null, null, null,
				DESCRIPTION)), 400);
		assertProblem(post("/api/postings/intake", pasteJson(LINKEDIN_URL, "Java Developer", " ", null, null, null,
				DESCRIPTION)), 400);
		assertProblem(post("/api/postings/intake", pasteJson(LINKEDIN_URL, "Java Developer", "Acme", null, null, null,
				"")), 400);
		assertProblem(post("/api/postings/intake", pasteJson(null, "Java Developer", "Acme", null, null, null,
				"x".repeat(50_001))), 400);
		assertProblem(post("/api/postings/intake", "{\"title\":\"Java\",\"company\":\"Acme\",\"description\":\"d\","
				+ "\"workMode\":\"SOMETIMES\"}"), 400);
		assertThat(count("select count(*) from sourcing_posting")).isZero();
	}

	@Test
	void aUrlThatIsNotHttpIsRefusedWith400() throws Exception {
		for (String url : List.of("ftp://x", "javascript:alert(1)", "linkedin.com/jobs/view/1")) {
			HttpResponse<String> response = post("/api/postings/intake",
					pasteJson(url, "Java Developer", "Acme", null, null, null, DESCRIPTION));
			assertProblem(response, 400);
		}
		assertThat(count("select count(*) from sourcing_posting")).isZero();
		assertThat(count("select count(*) from pipeline_run")).isZero();
	}

	@Test
	void aPasteWhoseRunCannotBeQueuedIsStill202WithNoRunId() throws Exception {
		runs.failWith(new IllegalStateException("The pipeline is shutting down"));

		JsonNode answer = paste(LINKEDIN_URL, "Java Backend Developer", "Acme Payments", "Kochi", null, null,
				DESCRIPTION);

		assertThat(answer.get("outcome").asString()).isEqualTo("CREATED");
		assertThat(answer.get("runId").isNull()).isTrue();
		assertThat(stage(id(answer, "postingId"))).as("stored; the next full Run processes it")
			.containsExactly("NEW", null);
	}

	// --- Helpers -------------------------------------------------------------------------------------------------

	/** Pastes a job, checks the 202 and returns the answer. */
	private JsonNode paste(String url, String title, String company, String location, String workMode,
			String salaryText, String description) throws Exception {
		HttpResponse<String> response = post("/api/postings/intake",
				pasteJson(url, title, company, location, workMode, salaryText, description));
		assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
		return JSON.readTree(response.body());
	}

	private static String pasteJson(String url, String title, String company, String location, String workMode,
			String salaryText, String description) {
		ObjectNode body = JSON.createObjectNode();
		body.put("url", url);
		body.put("title", title);
		body.put("company", company);
		body.put("location", location);
		body.put("workMode", workMode);
		body.put("salaryText", salaryText);
		body.put("description", description);
		return body.toString();
	}

	private static String json(String field, String value) {
		ObjectNode body = JSON.createObjectNode();
		body.put(field, value);
		return body.toString();
	}

	/** The answer's Run id, once that Run has finished. */
	private UUID awaitRun(JsonNode answer) {
		assertThat(answer.get("runId").isNull()).as("a Run started").isFalse();
		return awaitRun(answer.get("runId").asString());
	}

	private UUID awaitRun(String runId) {
		UUID run = UUID.fromString(runId);
		await("Run " + run + " to finish",
				() -> count("select count(*) from pipeline_run where id = ? and status <> 'RUNNING'", run) == 1);
		return run;
	}

	/** A collected posting first seen an hour before {@link #NOW}, credited to one source row. */
	private UUID posting(String title, String company, String location, String stage, String dropReason,
			String description, String source, String url) {
		UUID id = UUID.randomUUID();
		Timestamp firstSeen = Timestamp.from(NOW.minus(Duration.ofHours(1)));
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, normalized_company, normalized_title,
				    normalized_location, first_seen_at, stage, drop_reason)
				values (?, ?, ?, ?, ?, 'ONSITE', ?, '{}', 'PUBLISHED', ?, ?, ?, ?, ?, ?, ?)""", id, url, url, company,
				title, location, description, Normalization.company(company), Normalization.title(title),
				Normalization.location(location, List.of()), firstSeen, stage, dropReason);
		jdbc.update("""
				insert into sourcing_posting_source (id, posting_id, source_name, source_url, external_id, first_seen_at)
				values (gen_random_uuid(), ?, ?, ?, ?, ?)""", id, source, url, url, firstSeen);
		return id;
	}

	private String generatedBody(UUID postingId) {
		return jdbc.queryForObject("select generated_body from drafting_draft where posting_id = ?", String.class,
				postingId);
	}

	private void score(UUID postingId, String kind, int score) {
		jdbc.update("""
				insert into scoring_score (id, posting_id, kind, score, summary, profile_version, created_at, engine)
				values (gen_random_uuid(), ?, ?, ?, 'Stored.', 'v', now(), 'KEYWORD')""", postingId, kind, score);
	}

	private JsonNode detail(UUID postingId) throws Exception {
		HttpResponse<String> response = get("/api/inbox/postings/" + postingId);
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private JsonNode list(String view) throws Exception {
		HttpResponse<String> response = get("/api/inbox/postings?view=" + view);
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private static List<UUID> ids(JsonNode list) {
		List<UUID> ids = new ArrayList<>();
		list.get("postings").forEach(posting -> ids.add(UUID.fromString(posting.get("id").asString())));
		return ids;
	}

	/** Each credit as "sourceName sourceUrl site", {@code null} for a missing value. */
	private static List<String> credits(JsonNode detail) {
		List<String> lines = new ArrayList<>();
		detail.get("posting").get("credits").forEach(credit -> lines.add(text(credit.get("sourceName")) + " "
				+ text(credit.get("sourceUrl")) + " " + text(credit.get("site"))));
		return lines;
	}

	private static String text(JsonNode node) {
		return node == null || node.isNull() ? "null" : node.asString();
	}

	private static UUID id(JsonNode answer, String field) {
		return UUID.fromString(answer.get(field).asString());
	}

	private static void assertProblem(HttpResponse<String> response, int status) throws Exception {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		assertThat(response.headers().firstValue("Content-Type"))
			.hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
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

	/** A fixed clock, a collector that collects nothing, the recording HTTP fake, and Runs that can fail queuing. */
	@TestConfiguration(proxyBeanMethods = false)
	static class FakesConfig {

		@Bean
		@Primary
		SettableClock settableClock() {
			return new SettableClock(NOW);
		}

		@Bean
		@Primary
		SwitchableHttp switchableHttp() {
			return new SwitchableHttp();
		}

		@Bean
		@Primary
		HeldCollector heldCollector() {
			return new HeldCollector();
		}

		@Bean
		@Primary
		SwitchableRuns switchableRuns(@Qualifier("runExecutor") Runs real) {
			return new SwitchableRuns(real);
		}

	}

	/** Collects nothing; can be made to hold a full Run in its collection step until released. */
	static final class HeldCollector implements PostingCollector {

		private volatile CountDownLatch held = new CountDownLatch(0);

		private volatile CountDownLatch release = new CountDownLatch(0);

		void hold() {
			held = new CountDownLatch(1);
			release = new CountDownLatch(1);
		}

		void awaitHeld() throws InterruptedException {
			assertThat(held.await(WAIT.toSeconds(), TimeUnit.SECONDS)).as("the Run reached collection").isTrue();
		}

		void release() {
			release.countDown();
		}

		@Override
		public CollectionReport collect(Instant runStart) {
			held.countDown();
			try {
				release.await(WAIT.toSeconds(), TimeUnit.SECONDS);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
			return new CollectionReport(runStart, List.of());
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

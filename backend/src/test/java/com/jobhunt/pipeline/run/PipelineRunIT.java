package com.jobhunt.pipeline.run;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import com.jobhunt.JobHuntApplication;
import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.pipeline.RunTrigger;
import com.jobhunt.pipeline.Runs;
import com.jobhunt.platform.Ist;
import com.jobhunt.platform.SettableClock;
import com.jobhunt.platform.http.FakeOutboundHttp;
import com.jobhunt.platform.http.SwitchableHttp;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.sourcing.CollectionReport;
import com.jobhunt.sourcing.PostingCollector;
import com.jobhunt.sourcing.source.Fixtures;
import com.jobhunt.sourcing.source.HimalayasJobSource;
import com.jobhunt.sourcing.source.HimalayasTestSources;
import com.jobhunt.sourcing.source.InfoparkJobSource;
import com.jobhunt.sourcing.source.InfoparkTestSources;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.postgresql.PostgreSQLContainer;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.support.SimpleTriggerContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs end to end (AD-3, AD-13, AD-22): real server, real Postgres, a settable platform clock, and saved Himalayas,
 * Jobicy and Infopark responses served by {@link FakeOutboundHttp}. The collector is wrapped by a gate a test can
 * close to hold a Run open, or set to throw. Covers the story 5 I/O matrix rows that need the database, the lock,
 * the HTTP API or the Spring context; {@code DueCheckTest} and {@code ZeroResultsTest} cover the rules exhaustively.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = PipelineRunIT.OVERRIDE_BEANS)
@Import({ TestcontainersConfiguration.class, PipelineRunIT.FakesConfig.class })
class PipelineRunIT {

	static final String OVERRIDE_BEANS = "spring.main.allow-bean-definition-overriding=true";

	/** Property giving the fake clock's starting instant; {@link #MORNING} when absent. */
	static final String CLOCK_START = "pipeline-it.clock-start";

	/** 2026-11-04 05:30 IST. */
	static final Instant MORNING = ist(5, 30);

	private static final Duration WAIT = Duration.ofSeconds(30);

	private static final String JOBICY_FEED = "https://jobicy.com/api/jobs?count=100&industry=engineering";

	private static final String INFOPARK_LIST = "https://infopark.in/companies-job?page=";

	private static final JsonMapper JSON = JsonMapper.builder().build();

	/** The scoring step's run-wide row when no posting was NEW; tests have no key, so the keyword engine is in force. */
	private static final String SCORING_NOTHING_TO_DO = "SCORING null null null SUCCESS engine KEYWORD";

	/** The contacts step's run-wide row when no posting was {@code SCORED}. */
	private static final String CONTACTS_NOTHING_TO_DO = "CONTACTS null null null SUCCESS null";

	/** The drafting step's run-wide row when there was nothing to draft (no key: the free engine). */
	private static final String DRAFTING_NOTHING_TO_DO = "DRAFTING null null null SUCCESS engine FREE";

	@LocalServerPort
	private int port;

	@Autowired
	private RunExecutor executor;

	@Autowired
	private Runs runs;

	@Autowired
	private RunRetention retention;

	@Autowired
	private GatedCollector collector;

	@Autowired
	private SettableClock clock;

	@Autowired
	private SwitchableHttp switchableHttp;

	@Autowired
	private CandidateProfile profile;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private ApplicationContext context;

	@Autowired
	private PostgreSQLContainer postgres;

	private FakeOutboundHttp http;

	@BeforeEach
	void startWithNoRunsAndAnEmptyStore() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, contacts_contact, contacts_posting_state,"
				+ " contacts_suppressed_value, scoring_score,"
				+ " sourcing_posting_contact, sourcing_posting_source, sourcing_posting,"
				+ " sourcing_source_baseline");
		collector.reset();
		http = new FakeOutboundHttp();
		switchableHttp.use(http);
		clock.set(MORNING);
	}

	@AfterEach
	void leaveNoRunActive() {
		collector.open();
		await("every Run to finish", () -> count("select count(*) from pipeline_run where status = 'RUNNING'") == 0);
	}

	@Test
	void theMorningCronStartsAFullRunThatCollectsEverySource() {
		serveSources();

		UUID id = executor.startFullIfDue(RunTrigger.CRON).orElseThrow();

		awaitFinished(id);
		assertThat(run(id)).containsEntry("kind", "FULL")
			.containsEntry("trigger", "CRON")
			.containsEntry("status", "SUCCESS")
			.containsEntry("error", null)
			.containsEntry("posting_ids", null)
			.containsEntry("llm_calls", 0)
			.containsEntry("llm_input_tokens", 0L)
			.containsEntry("llm_output_tokens", 0L)
			.containsEntry("started_at", Timestamp.from(MORNING))
			.containsEntry("finished_at", Timestamp.from(MORNING));
		assertThat(sources(id)).containsExactly("himalayas 9 9 0 null", "infopark 0 0 0 null", "jobicy 30 30 0 null");
		assertThat(steps(id)).as("nothing NEW to score after a baseline")
			.containsExactly("COLLECTION null null null SUCCESS null", SCORING_NOTHING_TO_DO, CONTACTS_NOTHING_TO_DO,
					DRAFTING_NOTHING_TO_DO);
		assertThat(count("select count(*) from sourcing_posting")).as("the sources' baselines were stored").isEqualTo(39);
		assertThat(collector.collections()).isEqualTo(1);
	}

	@Test
	void aRunWithOneSourceDownIsPartialAndKeepsThatSourcesError() {
		serveSources();
		http.respond(himalayasSearch(profile.searchTerms().getFirst(), "country=IN", 1), 503, "Service Unavailable");

		UUID id = runs.startFull(RunTrigger.MANUAL).orElseThrow();

		awaitFinished(id);
		assertThat(run(id)).containsEntry("status", "PARTIAL").containsEntry("error", null);
		List<String> sources = sources(id);
		assertThat(sources).hasSize(3);
		assertThat(sources.getFirst()).startsWith("himalayas 0 0 0 ").contains("HTTP 503");
		assertThat(sources.subList(1, 3)).containsExactly("infopark 0 0 0 null", "jobicy 30 30 0 null");
		assertThat(steps(id)).hasSize(4).endsWith(SCORING_NOTHING_TO_DO, CONTACTS_NOTHING_TO_DO,
				DRAFTING_NOTHING_TO_DO);
		assertThat(steps(id).getFirst()).contains("PARTIAL Failed sources: himalayas");
	}

	@Test
	void aRunWithEverySourceDownFailsWithTheErrorsStoredPerSource() {
		UUID id = runs.startFull(RunTrigger.MANUAL).orElseThrow();

		awaitFinished(id);
		assertThat(run(id)).containsEntry("status", "FAILED").containsEntry("error", "Every source failed");
		assertThat(jdbc.queryForList("select source_name from pipeline_run_source where run_id = ? and error like"
				+ " '%has no response for%' order by 1", String.class, id))
			.containsExactly("himalayas", "infopark", "jobicy");
		assertThat(steps(id)).hasSize(4).endsWith(SCORING_NOTHING_TO_DO, CONTACTS_NOTHING_TO_DO,
				DRAFTING_NOTHING_TO_DO);
		assertThat(steps(id).getFirst()).startsWith("COLLECTION null null null FAILED");
	}

	@Test
	void aCollectionStepThatThrowsFailsTheRun() {
		collector.failWith(new IllegalStateException("database went away"));

		UUID id = runs.startFull(RunTrigger.MANUAL).orElseThrow();

		awaitFinished(id);
		assertThat(run(id)).containsEntry("status", "FAILED")
			.containsEntry("error", "Collection failed: database went away");
		assertThat(sources(id)).isEmpty();
		assertThat(steps(id)).containsExactly("COLLECTION null null null FAILED Collection failed: database went away",
				SCORING_NOTHING_TO_DO, CONTACTS_NOTHING_TO_DO, DRAFTING_NOTHING_TO_DO);
	}

	@Test
	void noSecondFullRunStartsWhileOneIsActive() throws Exception {
		collector.close();
		UUID active = runs.startFull(RunTrigger.MANUAL).orElseThrow();
		collector.awaitEntered();

		assertThat(runs.startFull(RunTrigger.MANUAL)).isEmpty();
		assertThat(executor.startFullIfDue(RunTrigger.DUE_CHECK)).as("due-check").isEmpty();
		assertThat(executor.startFullIfDue(RunTrigger.CRON)).as("cron").isEmpty();
		assertThat(lockFreeFromAnotherSession()).as("the lock is a Postgres lock").isFalse();
		HttpResponse<String> conflict = postRuns(port);
		assertThat(conflict.statusCode()).isEqualTo(409);
		assertThat(conflict.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("application/problem+json"));
		JsonNode problem = JSON.readTree(conflict.body());
		assertThat(problem.get("status").asInt()).isEqualTo(409);
		assertThat(problem.get("detail").asString()).isEqualTo("A Run is already active.");

		collector.open();
		awaitFinished(active);
		assertThat(count("select count(*) from pipeline_run")).isEqualTo(1);
		assertThat(lockFreeFromAnotherSession()).as("released when the Run finished").isTrue();
	}

	@Test
	void aTargetedRunQueuesBehindTheActiveRunThenRunsWithoutCollection() throws Exception {
		collector.close();
		UUID full = runs.startFull(RunTrigger.MANUAL).orElseThrow();
		collector.awaitEntered();
		UUID posting = UUID.randomUUID();

		UUID targeted = runs.startTargeted(List.of(posting), RunTrigger.MANUAL);

		Thread.sleep(500);
		assertThat(count("select count(*) from pipeline_run where id = ?", targeted)).as("still queued").isZero();
		clock.set(MORNING.plusSeconds(60));
		collector.open();
		awaitFinished(full);
		awaitFinished(targeted);
		Map<String, Object> row = run(targeted);
		assertThat(row).containsEntry("kind", "TARGETED")
			.containsEntry("trigger", "MANUAL")
			.containsEntry("status", "SUCCESS")
			.containsEntry("started_at", Timestamp.from(MORNING.plusSeconds(60)));
		assertThat(jdbc.queryForList("select unnest(posting_ids) from pipeline_run where id = ?", UUID.class, targeted))
			.containsExactly(posting);
		assertThat(collector.collections()).as("only the full Run collected").isEqualTo(1);
		assertThat(sources(targeted)).isEmpty();
		assertThat(steps(targeted)).as("its posting does not exist").containsExactly(SCORING_NOTHING_TO_DO,
				CONTACTS_NOTHING_TO_DO, DRAFTING_NOTHING_TO_DO);
	}

	@Test
	void aRunLeftRunningByACrashIsMarkedInterruptedAtStartupAndTheDueCheckMayStartAnother() {
		UUID crashed = insertRun("FULL", "CRON", "RUNNING", MORNING, null);
		clock.set(ist(5, 40));

		executor.afterSingletonsInstantiated();

		assertThat(run(crashed)).containsEntry("status", "FAILED")
			.containsEntry("error", RunExecutor.INTERRUPTED)
			.containsEntry("finished_at", Timestamp.from(ist(5, 40)));
		clock.set(ist(5, 45));
		Optional<UUID> next = executor.startFullIfDue(RunTrigger.DUE_CHECK);
		assertThat(next).isPresent();
		awaitFinished(next.get());
	}

	@Test
	void theDueCheckStartsALateRunAndRespectsTheDaysRuns() {
		// Laptop woke late: yesterday's Run only.
		insertRun("FULL", "CRON", "SUCCESS", MORNING.minus(Duration.ofDays(1)), MORNING.minus(Duration.ofDays(1)));
		clock.set(ist(4, 45));
		assertThat(executor.startFullIfDue(RunTrigger.DUE_CHECK)).as("before 05:00").isEmpty();
		clock.set(ist(7, 10));
		UUID late = executor.startFullIfDue(RunTrigger.DUE_CHECK).orElseThrow();
		awaitFinished(late);
		assertThat(run(late)).containsEntry("trigger", "DUE_CHECK").containsEntry("status", "FAILED");

		// Failed retry: two more failed Runs make three today, and then none more.
		clock.set(ist(7, 25));
		awaitFinished(executor.startFullIfDue(RunTrigger.DUE_CHECK).orElseThrow());
		clock.set(ist(7, 40));
		awaitFinished(executor.startFullIfDue(RunTrigger.DUE_CHECK).orElseThrow());
		clock.set(ist(7, 55));
		assertThat(executor.startFullIfDue(RunTrigger.DUE_CHECK)).as("three full Runs today").isEmpty();
		assertThat(runs.startFull(RunTrigger.MANUAL)).as("Run now is not capped").isPresent();
	}

	@Test
	void theDueCheckStartsNothingOnceAPartialRunIsDone() {
		insertRun("FULL", "CRON", "PARTIAL", MORNING, MORNING.plusSeconds(600));
		clock.set(ist(9, 0));

		assertThat(executor.startFullIfDue(RunTrigger.DUE_CHECK)).isEmpty();
		assertThat(count("select count(*) from pipeline_run")).isEqualTo(1);
	}

	@Test
	void retentionDeletesRunsOlderThan90DaysWithTheirRows() {
		UUID old = insertRunWithRows(MORNING.minus(Duration.ofDays(91)));
		UUID kept = insertRunWithRows(MORNING.minus(Duration.ofDays(89)));

		assertThat(retention.purge()).isEqualTo(1);

		assertThat(jdbc.queryForList("select id from pipeline_run", UUID.class)).containsExactly(kept);
		assertThat(count("select count(*) from pipeline_run_source where run_id = ?", old)).isZero();
		assertThat(count("select count(*) from pipeline_run_step where run_id = ?", old)).isZero();
		assertThat(count("select count(*) from pipeline_run_source where run_id = ?", kept)).isEqualTo(1);
		assertThat(count("select count(*) from pipeline_run_step where run_id = ?", kept)).isEqualTo(1);
	}

	@Test
	void runNowStartsAFullRunAndRunHealthShowsItRunningThenItsResult() throws Exception {
		JsonNode before = runHealth();
		assertThat(before.get("running").asBoolean()).isFalse();
		assertThat(before.has("lastRun")).as("no Run yet").isFalse();
		assertThat(before.get("zeroResultSources")).isEmpty();
		serveSources();
		collector.close();

		HttpResponse<String> accepted = postRuns(port);

		assertThat(accepted.statusCode()).isEqualTo(202);
		UUID id = UUID.fromString(JSON.readTree(accepted.body()).get("id").asString());
		collector.awaitEntered();
		JsonNode running = runHealth();
		assertThat(running.get("running").asBoolean()).isTrue();
		assertThat(running.get("lastRun").get("id").asString()).isEqualTo(id.toString());
		assertThat(running.get("lastRun").get("status").asString()).isEqualTo("RUNNING");
		assertThat(running.get("lastRun").get("trigger").asString()).isEqualTo("MANUAL");
		assertThat(running.get("lastRun").get("finishedAt").isNull()).isTrue();

		clock.set(ist(5, 31));
		collector.open();
		awaitFinished(id);

		JsonNode done = runHealth();
		assertThat(done.get("running").asBoolean()).isFalse();
		JsonNode last = done.get("lastRun");
		assertThat(last.get("status").asString()).isEqualTo("SUCCESS");
		assertThat(last.get("kind").asString()).isEqualTo("FULL");
		assertThat(last.get("startedAt").asString()).isEqualTo("2026-11-04T05:30:00+05:30");
		assertThat(last.get("finishedAt").asString()).isEqualTo("2026-11-04T05:31:00+05:30");
		assertThat(last.get("error").isNull()).isTrue();
		assertThat(last.get("llmCalls").asInt()).isZero();
		assertThat(last.get("sources")).extracting(source -> source.get("source").asString())
			.containsExactly("himalayas", "infopark", "jobicy");
		JsonNode jobicy = last.get("sources").get(2);
		assertThat(jobicy.get("fetched").asInt()).isEqualTo(30);
		assertThat(jobicy.get("newPostings").asInt()).isEqualTo(30);
		assertThat(jobicy.get("eligible").asInt()).isZero();
		assertThat(jobicy.get("error").isNull()).isTrue();
		assertThat(done.get("zeroResultSources")).as("one Run only").isEmpty();
	}

	@Test
	void runHealthFlagsASourceThatFetchedNothingOnTheLastTwoFinishedFullRuns() throws Exception {
		UUID older = insertRun("FULL", "CRON", "SUCCESS", MORNING.minus(Duration.ofDays(1)),
				MORNING.minus(Duration.ofDays(1)));
		insertSource(older, "infopark", 0, null);
		insertSource(older, "jobicy", 0, null);
		UUID newer = insertRun("FULL", "CRON", "PARTIAL", MORNING, MORNING);
		insertSource(newer, "infopark", 0, null);
		insertSource(newer, "jobicy", 12, null);
		// Neither a running full Run nor a targeted Run counts; the last Run shown is the latest full Run.
		UUID running = insertRun("FULL", "MANUAL", "RUNNING", MORNING.plusSeconds(60), null);
		insertRun("TARGETED", "MANUAL", "SUCCESS", MORNING.plusSeconds(120), MORNING.plusSeconds(120));
		try {
			JsonNode health = runHealth();

			assertThat(health.get("zeroResultSources")).extracting(JsonNode::asString).containsExactly("infopark");
			assertThat(health.get("lastRun").get("id").asString()).isEqualTo(running.toString());
			assertThat(health.get("lastRun").get("kind").asString()).isEqualTo("FULL");
			assertThat(health.get("lastRun").get("status").asString()).isEqualTo("RUNNING");
			assertThat(health.get("running").asBoolean()).isTrue();
		}
		finally {
			jdbc.update("delete from pipeline_run where status = 'RUNNING'");
		}
	}

	@Test
	void theZeroResultsFlagFollowsTheLastTwoFullRunsThatCollected() throws Exception {
		zeroRun(MORNING.minus(Duration.ofDays(3)), 0);
		zeroRun(MORNING.minus(Duration.ofDays(2)), 0);
		assertThat(zeroResultSources()).containsExactly("infopark");

		zeroRun(MORNING.minus(Duration.ofDays(1)), 12);
		assertThat(zeroResultSources()).as("fetched again on the newest Run").isEmpty();

		zeroRun(MORNING.minusSeconds(120), 0);
		zeroRun(MORNING.minusSeconds(60), 0);
		assertThat(zeroResultSources()).as("two newer zero Runs").containsExactly("infopark");

		insertRun("FULL", "MANUAL", "FAILED", MORNING, MORNING);
		assertThat(zeroResultSources()).as("a newest Run that stored no source rows does not clear it")
			.containsExactly("infopark");
	}

	@Test
	void theLockHolderFailsAStrayRunningRunSoTheDueCheckIsNotBlocked() {
		UUID stray = insertRun("FULL", "CRON", "RUNNING", MORNING, null);
		clock.set(ist(7, 10));

		UUID next = executor.startFullIfDue(RunTrigger.DUE_CHECK).orElseThrow();

		awaitFinished(next);
		assertThat(run(stray)).containsEntry("status", "FAILED")
			.containsEntry("error", RunExecutor.INTERRUPTED)
			.containsEntry("finished_at", Timestamp.from(ist(7, 10)));
		assertThat(run(next)).containsEntry("trigger", "DUE_CHECK");
	}

	@Test
	void theSchedulerEntryPointsStartRunsThroughTheDueCheckRule() {
		PipelineScheduler scheduler = new PipelineScheduler(executor, retention, clock);

		clock.set(ist(5, 30));
		scheduler.dueCheck();
		assertThat(count("select count(*) from pipeline_run")).as("the cron owns 05:30").isZero();

		scheduler.morningCron();
		UUID cron = jdbc.queryForObject("select id from pipeline_run", UUID.class);
		awaitFinished(cron);
		assertThat(run(cron)).containsEntry("trigger", "CRON").containsEntry("status", "FAILED");

		jdbc.execute("truncate pipeline_run cascade");
		clock.set(ist(7, 10));
		scheduler.dueCheck();
		UUID late = jdbc.queryForObject("select id from pipeline_run", UUID.class);
		awaitFinished(late);
		assertThat(run(late)).containsEntry("trigger", "DUE_CHECK");

		jdbc.execute("truncate pipeline_run cascade");
		insertRun("FULL", "CRON", "PARTIAL", MORNING, MORNING.plusSeconds(600));
		clock.set(ist(9, 0));
		scheduler.dueCheck();
		assertThat(count("select count(*) from pipeline_run")).as("done for the day").isEqualTo(1);
	}

	@Test
	void theSchedulerExistsOnlyWhenEnabledAndRunNowWorksUnderDev() throws Exception {
		assertThat(context.getBeanNamesForType(PipelineScheduler.class)).as("disabled by default").isEmpty();
		assertThat(context.getBeanNamesForType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();

		try (ConfigurableApplicationContext local = startInstance("local")) {
			assertThat(local.getBeanNamesForType(PipelineScheduler.class)).hasSize(1);
			List<String> crons = local.getBean(ScheduledTaskHolder.class)
				.getScheduledTasks()
				.stream()
				.map(ScheduledTask::getTask)
				.filter(CronTask.class::isInstance)
				.map(task -> ((CronTask) task).getExpression())
				.sorted()
				.toList();
			assertThat(crons).containsExactly("0 */15 * * * *", "0 30 5 * * *");
			// From 04:30 IST: proves both crons run in Asia/Kolkata, not the JVM's zone.
			SimpleTriggerContext from0430 = new SimpleTriggerContext(Clock.fixed(ist(4, 30), ZoneOffset.UTC));
			Map<String, Instant> next = local.getBean(ScheduledTaskHolder.class)
				.getScheduledTasks()
				.stream()
				.map(ScheduledTask::getTask)
				.filter(CronTask.class::isInstance)
				.map(CronTask.class::cast)
				.collect(Collectors.toMap(CronTask::getExpression, task -> task.getTrigger().nextExecution(from0430)));
			assertThat(next).containsEntry("0 30 5 * * *", ist(5, 30)).containsEntry("0 */15 * * * *", ist(4, 45));
			assertThat(local.getBean(ScheduledTaskHolder.class).getScheduledTasks())
				.as("the pipeline's four, contact, application contact and draft edit retention, and No response")
				.hasSize(8);
			assertThat(local.containsBean("contactRetentionScheduler")).isTrue();
			assertThat(local.containsBean("draftRetentionScheduler")).isTrue();
			assertThat(local.containsBean("applicationRetentionScheduler")).isTrue();
			assertThat(local.containsBean("noResponseScheduler")).isTrue();
			List<FixedDelayTask> noResponse = local.getBean(ScheduledTaskHolder.class)
				.getScheduledTasks()
				.stream()
				.map(ScheduledTask::getTask)
				.filter(FixedDelayTask.class::isInstance)
				.map(FixedDelayTask.class::cast)
				.filter(task -> task.getRunnable().toString().contains("NoResponseScheduler"))
				.toList();
			assertThat(noResponse).as("about two minutes after startup, then hourly").singleElement().satisfies(task -> {
				assertThat(task.getInitialDelayDuration()).isEqualTo(Duration.ofMinutes(2));
				assertThat(task.getIntervalDuration()).isEqualTo(Duration.ofHours(1));
			});
		}

		try (ConfigurableApplicationContext dev = startInstance("dev")) {
			assertThat(dev.getBeanNamesForType(PipelineScheduler.class)).isEmpty();
			assertThat(dev.containsBean("contactRetentionScheduler")).isFalse();
			assertThat(dev.containsBean("applicationRetentionScheduler")).isFalse();
			assertThat(dev.containsBean("draftRetentionScheduler")).isFalse();
			assertThat(dev.containsBean("noResponseScheduler")).isFalse();
			assertThat(dev.getBeanNamesForType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
			int devPort = ((WebServerApplicationContext) dev).getWebServer().getPort();

			HttpResponse<String> accepted = postRuns(devPort);

			assertThat(accepted.statusCode()).isEqualTo(202);
			UUID id = UUID.fromString(JSON.readTree(accepted.body()).get("id").asString());
			awaitFinished(id);
			assertThat(run(id)).containsEntry("trigger", "MANUAL");
		}
	}

	@Test
	void theDevOnlyCollectionEndpointIsGone() throws Exception {
		try (HttpClient client = HttpClient.newHttpClient()) {
			HttpResponse<String> response = client.send(
					HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/sourcing/collections"))
						.POST(HttpRequest.BodyPublishers.noBody())
						.build(),
					HttpResponse.BodyHandlers.ofString());
			assertThat(response.statusCode()).isIn(404, 405);
		}
	}

	/**
	 * A second app instance on the same database. Its clock starts at 04:00 IST, before the context refreshes, so
	 * neither its startup due-check nor a wall-clock quarter-hour tick can start a Run.
	 */
	private ConfigurableApplicationContext startInstance(String profile) {
		ConfigurableApplicationContext instance = new SpringApplicationBuilder(JobHuntApplication.class,
				FakesConfig.class)
			.web(WebApplicationType.SERVLET)
			.profiles(profile)
			.run("--server.port=0", "--spring.jmx.enabled=false", "--" + OVERRIDE_BEANS,
					"--" + CLOCK_START + "=" + ist(4, 0),
					"--spring.datasource.url=" + postgres.getJdbcUrl(),
					"--spring.datasource.username=" + postgres.getUsername(),
					"--spring.datasource.password=" + postgres.getPassword());
		return instance;
	}

	/** Every source answers: Himalayas and Jobicy with their day-1 fixtures, Infopark with an empty list. */
	private void serveSources() {
		String empty = Fixtures.read("himalayas/empty.json");
		for (String term : profile.searchTerms()) {
			for (String scope : List.of("country=IN", "worldwide=true")) {
				http.respond(himalayasSearch(term, scope, 1), 200, empty);
				http.respond(himalayasSearch(term, scope, 2), 200, empty);
			}
		}
		String first = profile.searchTerms().getFirst();
		http.respond(himalayasSearch(first, "country=IN", 1), 200, Fixtures.read("himalayas/search-page1.json"));
		http.respond(himalayasSearch(first, "worldwide=true", 1), 200, Fixtures.read("himalayas/search-worldwide.json"));
		http.respond(JOBICY_FEED, 200, Fixtures.read("jobicy/it-day1.json"));
		http.respond(INFOPARK_LIST + 1, 200, Fixtures.read("infopark/list-empty.html"));
	}

	private static String himalayasSearch(String term, String scope, int page) {
		return "https://himalayas.app/jobs/api/search?q=" + URLEncoder.encode(term, StandardCharsets.UTF_8).replace("+", "%20")
				+ "&" + scope + "&sort=recent&page=" + page;
	}

	private static Instant ist(int hour, int minute) {
		return LocalDateTime.of(2026, 11, 4, hour, minute).atZone(Ist.ZONE).toInstant();
	}

	private boolean lockFreeFromAnotherSession() throws Exception {
		try (Connection connection = dataSource.getConnection();
				PreparedStatement lock = connection.prepareStatement("select pg_try_advisory_lock(?)");
				PreparedStatement unlock = connection.prepareStatement("select pg_advisory_unlock(?)")) {
			lock.setLong(1, PipelineLock.KEY);
			boolean taken;
			try (ResultSet rows = lock.executeQuery()) {
				rows.next();
				taken = rows.getBoolean(1);
			}
			if (taken) {
				unlock.setLong(1, PipelineLock.KEY);
				unlock.executeQuery().close();
			}
			return taken;
		}
	}

	private UUID insertRun(String kind, String trigger, String status, Instant startedAt, Instant finishedAt) {
		UUID id = UUID.randomUUID();
		jdbc.update("insert into pipeline_run (id, kind, trigger, posting_ids, started_at, finished_at, status)"
				+ " values (?, ?, ?, case when ? = 'TARGETED' then array[gen_random_uuid()] end, ?, ?, ?)", id, kind,
				trigger, kind, Timestamp.from(startedAt), finishedAt == null ? null : Timestamp.from(finishedAt), status);
		return id;
	}

	private void insertSource(UUID runId, String source, int fetched, String error) {
		jdbc.update("insert into pipeline_run_source (id, run_id, source_name, fetched, new_postings, eligible, error)"
				+ " values (?, ?, ?, ?, 0, 0, ?)", UUID.randomUUID(), runId, source, fetched, error);
	}

	private UUID insertRunWithRows(Instant startedAt) {
		UUID id = insertRun("FULL", "CRON", "SUCCESS", startedAt, startedAt);
		insertSource(id, "jobicy", 3, null);
		jdbc.update("insert into pipeline_run_step (id, run_id, step, outcome, started_at, finished_at)"
				+ " values (?, ?, 'COLLECTION', 'SUCCESS', ?, ?)", UUID.randomUUID(), id, Timestamp.from(startedAt),
				Timestamp.from(startedAt));
		return id;
	}

	/** A finished full Run with one source row: infopark with the given fetched count. */
	private void zeroRun(Instant startedAt, int infoparkFetched) {
		insertSource(insertRun("FULL", "CRON", "SUCCESS", startedAt, startedAt), "infopark", infoparkFetched, null);
	}

	private List<String> zeroResultSources() throws Exception {
		List<String> sources = new java.util.ArrayList<>();
		runHealth().get("zeroResultSources").forEach(source -> sources.add(source.asString()));
		return sources;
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

	private static HttpResponse<String> postRuns(int serverPort) throws Exception {
		try (HttpClient client = HttpClient.newHttpClient()) {
			return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + serverPort + "/api/runs"))
				.POST(HttpRequest.BodyPublishers.noBody())
				.build(), HttpResponse.BodyHandlers.ofString());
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

	private Map<String, Object> run(UUID id) {
		return jdbc.queryForMap("select kind, trigger, posting_ids, started_at, finished_at, status, error, llm_calls,"
				+ " llm_input_tokens, llm_output_tokens from pipeline_run where id = ?", id);
	}

	private List<String> sources(UUID runId) {
		return jdbc.queryForList("select source_name || ' ' || fetched || ' ' || new_postings || ' ' || eligible || ' '"
				+ " || coalesce(error, 'null') from pipeline_run_source where run_id = ? order by source_name",
				String.class, runId);
	}

	private List<String> steps(UUID runId) {
		return jdbc.queryForList("select step || ' ' || coalesce(posting_id::text, 'null') || ' '"
				+ " || coalesce(stage_before, 'null') || ' ' || coalesce(stage_after, 'null') || ' ' || outcome || ' '"
				+ " || coalesce(error, 'null') from pipeline_run_step where run_id = ?"
				+ " order by started_at, array_position(array['COLLECTION', 'SCORING', 'CONTACTS', 'DRAFTING'], step)", String.class,
				runId);
	}

	private int count(String sql, Object... args) {
		Integer count = jdbc.queryForObject(sql, Integer.class, args);
		return count == null ? 0 : count;
	}

	/** The platform clock and HTTP client replaced by fakes, zero-gap sources, and the gated collector. */
	@TestConfiguration(proxyBeanMethods = false)
	static class FakesConfig {

		@Bean
		@Primary
		SettableClock settableClock(Environment environment) {
			String start = environment.getProperty(CLOCK_START);
			return new SettableClock(start == null ? MORNING : Instant.parse(start));
		}

		@Bean
		@Primary
		SwitchableHttp switchableHttp() {
			return new SwitchableHttp();
		}

		/** Overrides the component of the same name: no pause between requests to the fake. */
		@Bean
		HimalayasJobSource himalayasJobSource(SwitchableHttp http) {
			return HimalayasTestSources.withoutRequestGap(http);
		}

		/** Overrides the component of the same name: no pause between requests to the fake. */
		@Bean
		InfoparkJobSource infoparkJobSource(SwitchableHttp http) {
			return InfoparkTestSources.withoutRequestGap(http);
		}

		@Bean
		@Primary
		GatedCollector gatedCollector(@Qualifier("postingCollectionService") PostingCollector real) {
			return new GatedCollector(real);
		}

	}

	/**
	 * The real collector behind a gate: while closed, a collection waits for it to open. It can also be set to
	 * throw, and counts collections.
	 */
	static final class GatedCollector implements PostingCollector {

		private final PostingCollector real;

		private final Semaphore entered = new Semaphore(0);

		private final AtomicInteger collections = new AtomicInteger();

		private volatile CountDownLatch gate;

		private volatile RuntimeException failure;

		GatedCollector(PostingCollector real) {
			this.real = real;
		}

		@Override
		public CollectionReport collect(Instant runStart) {
			collections.incrementAndGet();
			entered.release();
			CountDownLatch current = gate;
			if (current != null) {
				try {
					if (!current.await(WAIT.toSeconds(), TimeUnit.SECONDS)) {
						throw new IllegalStateException("the test never opened the gate");
					}
				}
				catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
					throw new IllegalStateException(ex);
				}
			}
			RuntimeException toThrow = failure;
			if (toThrow != null) {
				throw toThrow;
			}
			return real.collect(runStart);
		}

		void reset() {
			open();
			failure = null;
			entered.drainPermits();
			collections.set(0);
		}

		void close() {
			gate = new CountDownLatch(1);
		}

		void open() {
			CountDownLatch current = gate;
			gate = null;
			if (current != null) {
				current.countDown();
			}
		}

		void failWith(RuntimeException ex) {
			failure = ex;
		}

		void awaitEntered() throws InterruptedException {
			if (!entered.tryAcquire(WAIT.toSeconds(), TimeUnit.SECONDS)) {
				throw new AssertionError("no collection started");
			}
		}

		int collections() {
			return collections.get();
		}

	}

}

package com.jobhunt.sourcing.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import java.net.URI;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.pipeline.RunTrigger;
import com.jobhunt.pipeline.Runs;
import com.jobhunt.platform.SettableClock;
import com.jobhunt.platform.http.FakeOutboundHttp;
import com.jobhunt.platform.http.SwitchableHttp;
import com.jobhunt.platform.mail.FakeMailboxPort;
import com.jobhunt.platform.mail.MailboxException;
import com.jobhunt.sourcing.AttachOutcome;
import com.jobhunt.sourcing.CollectionReport;
import com.jobhunt.sourcing.CollectionReport.SourceResult;
import com.jobhunt.sourcing.PastedPosting;
import com.jobhunt.sourcing.PostingCollector;
import com.jobhunt.sourcing.PostingIntake;
import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.sourcing.source.Fixtures;
import com.jobhunt.sourcing.source.NormalizedPosting;
import com.jobhunt.sourcing.source.alerts.AlertMessages;
import com.jobhunt.sourcing.watchlist.WatchListService;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * The {@code alerts} source end to end (story 16, CAP-14): the mailbox on, served by {@link FakeMailboxPort}, real
 * Postgres, the real collector and targeted Runs (the free keyword scorer; the test key is blank), and an
 * {@code OutboundHttp} fake, so no request reaches a real host. Himalayas gets no response and fails, Infopark serves
 * an empty list, and Jobicy is served only where a test needs another source to succeed. Covers every row of the
 * story's I/O matrix that needs the store; {@code AlertParsersTest}, {@code AlertJobSourceTest} and
 * {@code ImapMailboxTest} cover the parsing and the mailbox (read-only, allowlist, lookback).
 * <p>
 * The name-guess probe queued by an alert's company is marked done before each collection, so no test waits on it.
 */
@SpringBootTest(properties = "jobhunt.mailbox.enabled=true")
@Import({ TestcontainersConfiguration.class, AlertCollectionIT.FakesConfig.class })
class AlertCollectionIT {

	/** 2026-11-22 08:00 IST. */
	static final Instant RUN_1 = Instant.parse("2026-11-22T02:30:00Z");

	static final Instant RUN_2 = RUN_1.plus(Duration.ofDays(1));

	private static final Duration WAIT = Duration.ofSeconds(60);

	private static final String INFOPARK_LIST = "https://infopark.in/companies-job?page=1";

	private static final String JOBICY_FEED = "https://jobicy.com/api/jobs?count=100&industry=engineering";

	private static final String DESCRIPTION = """
			We are hiring a Java Backend Developer in Kochi.

			You will build microservices with Java 17, Spring Boot, Kafka, PostgreSQL and Docker.
			3+ years of experience required.""";

	@Autowired
	private PostingCollector collector;

	@Autowired
	private PostingIntake intake;

	@Autowired
	private Runs runs;

	@Autowired
	private FakeMailboxPort mailbox;

	@Autowired
	private SettableClock clock;

	@Autowired
	private SwitchableHttp switchableHttp;

	@MockitoSpyBean
	private WatchListService watchList;

	@Autowired
	private JdbcTemplate jdbc;

	private FakeOutboundHttp http;

	@BeforeEach
	void startEmpty() {
		awaitNoRun();
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, contacts_contact, contacts_posting_state, contacts_suppressed_value,"
				+ " scoring_score, sourcing_posting_contact, sourcing_posting_source, sourcing_posting,"
				+ " sourcing_source_baseline, sourcing_alert_message, sourcing_watchlist_company,"
				+ " sourcing_watchlist_probe");
		mailbox.reset();
		http = new FakeOutboundHttp();
		http.respond(INFOPARK_LIST, 200, Fixtures.read("infopark/list-empty.html"));
		switchableHttp.use(http);
		clock.set(RUN_1);
	}

	@AfterEach
	void leaveNoRunActive() {
		awaitNoRun();
	}

	// --- Acceptance: a LinkedIn alert's jobs are in the Run, credited to LinkedIn, prelim- then full-scored ------

	@Test
	void aLinkedInAlertBringsPreliminaryPostingsCreditedToLinkedInThatGetAFullScoreOnceADescriptionIsPasted() {
		baselineDone();
		mailbox.add(AlertMessages.linkedIn("<li-1@linkedin.com>", RUN_1.minus(Duration.ofHours(2)),
				List.<String[]>of(new String[] { "4012345678", "Java Backend Developer", "Acme Labs", "Kochi, Kerala (Hybrid)" },
						new String[] { "4012345679", "Spring Boot Developer", "Nimbus Systems", "Kochi, Kerala" },
						new String[] { "4012345680", "Java Developer", "Harbor Tech", "India (Remote)" })));

		SourceResult alerts = alerts(collect(RUN_1));

		assertThat(alerts).isEqualTo(new SourceResult("alerts", 3, 3, 3, 0, 0, 0, false, null));
		UUID acme = postingId("linkedin", "4012345678");
		assertThat(jdbc.queryForMap("select * from sourcing_posting where id = ?", acme))
			.containsEntry("url", "https://www.linkedin.com/jobs/view/4012345678")
			.containsEntry("apply_url", "https://www.linkedin.com/jobs/view/4012345678")
			.containsEntry("title", "Java Backend Developer")
			.containsEntry("company", "Acme Labs")
			.containsEntry("location", "Kochi, Kerala (Hybrid)")
			.containsEntry("work_mode", WorkMode.HYBRID.name())
			.containsEntry("description", null)
			.containsEntry("stage", "NEW");
		assertThat(jdbc.queryForList("select source_name || ' ' || source_url || ' ' || external_id"
				+ " from sourcing_posting_source where posting_id = ?", String.class, acme))
			.containsExactly("linkedin https://www.linkedin.com/jobs/view/4012345678 4012345678");
		assertThat(jdbc.queryForObject("select posted_at from sourcing_posting_source where posting_id = ?",
				Instant.class, acme))
			.isEqualTo(RUN_1.minus(Duration.ofHours(2)));
		assertThat(jdbc.queryForMap("select * from sourcing_alert_message"))
			.containsEntry("message_id", "<li-1@linkedin.com>")
			.containsEntry("site", "linkedin")
			.containsEntry("received_at", Timestamp.from(RUN_1.minus(Duration.ofHours(2))))
			.containsEntry("postings_found", 3)
			.containsEntry("consumed_at", Timestamp.from(RUN_1));

		targeted(List.of(acme));
		assertThat(stage(acme)).isEqualTo("PRELIM_SCORED");
		assertThat(jdbc.queryForList("select kind from scoring_score where posting_id = ?", String.class, acme))
			.containsExactly("PRELIM");

		assertThat(intake.attachDescription(acme, DESCRIPTION)).isEqualTo(AttachOutcome.ATTACHED);
		targeted(List.of(acme));
		assertThat(jdbc.queryForList("select kind from scoring_score where posting_id = ?", String.class, acme))
			.as("the preliminary score replaced by the full one")
			.containsExactly("FULL");
		assertThat(stage(acme)).isIn("SCORED", "CONTACTS_READY", "DRAFTED");
	}

	@Test
	void theFirstSyncIsABaseline() {
		mailbox.add(AlertMessages.fixture("<li-1@linkedin.com>", AlertMessages.LINKEDIN_SENDER,
				RUN_1.minus(Duration.ofHours(2)), "linkedin-backend-bengaluru.html"));

		SourceResult alerts = alerts(collect(RUN_1));

		assertThat(alerts).isEqualTo(new SourceResult("alerts", 6, 6, 0, 0, 0, 0, true, null));
		assertThat(count("select count(*) from sourcing_posting where stage = 'DROPPED' and drop_reason = 'STALE'"))
			.isEqualTo(6);
		assertThat(count("select count(*) from sourcing_alert_message")).isEqualTo(1);
	}

	// --- Seen before, other sender, unparseable ---------------------------------------------------------------

	@Test
	void aConsumedMessageIsNotReadAgain() {
		baselineDone();
		mailbox.add(AlertMessages.fixture("<n-1@naukri.com>", AlertMessages.NAUKRI_SENDER,
				RUN_1.minus(Duration.ofHours(3)), "naukri-recommended.html"));
		assertThat(alerts(collect(RUN_1))).isEqualTo(new SourceResult("alerts", 15, 15, 15, 0, 0, 0, false, null));
		assertThat(count("select count(*) from sourcing_posting_source where source_name = 'naukri'")).isEqualTo(15);

		clock.set(RUN_2);
		SourceResult again = alerts(collect(RUN_2));

		assertThat(mailbox.calls().getLast()).containsExactly("<n-1@naukri.com>");
		assertThat(again).isEqualTo(new SourceResult("alerts", 0, 0, 0, 0, 0, 0, false, null));
		assertThat(count("select count(*) from sourcing_posting")).isEqualTo(15);
		assertThat(jdbc.queryForObject("select url from sourcing_posting p join sourcing_posting_source s"
				+ " on s.posting_id = p.id where s.source_name = 'naukri' and s.external_id = '181126017324'",
				String.class))
			.isEqualTo("https://www.naukri.com/jd/job-listings-software-developer-experion-kochi-thiruvananthapuram-4-to-9-years-181126017324");
	}

	@Test
	void mailFromAnotherSenderIsIgnoredAndNotConsumed() {
		baselineDone();
		mailbox.add(AlertMessages.fixture("<x@example.com>", "jobs@example.com", RUN_1.minus(Duration.ofHours(1)),
				"linkedin-backend-bengaluru.html"));

		SourceResult alerts = alerts(collect(RUN_1));

		assertThat(alerts).isEqualTo(new SourceResult("alerts", 0, 0, 0, 0, 0, 0, false, null));
		assertThat(count("select count(*) from sourcing_alert_message")).isZero();
		assertThat(count("select count(*) from sourcing_posting")).isZero();
	}

	@Test
	void anAlertWithNoRecognizableJobLinkIsConsumedWithNoPostings() {
		baselineDone();
		mailbox.add(AlertMessages.fixture("<neo@naukri.com>", "donotreply@naukri.com", RUN_1.minus(Duration.ofHours(1)),
				"naukri-neo-early-alert.html"));

		SourceResult alerts = alerts(collect(RUN_1));

		assertThat(alerts).isEqualTo(new SourceResult("alerts", 0, 0, 0, 0, 0, 1, false, null));
		assertThat(jdbc.queryForMap("select site, postings_found from sourcing_alert_message where message_id = ?",
				"<neo@naukri.com>"))
			.containsEntry("site", "naukri")
			.containsEntry("postings_found", 0);
	}

	// --- Duplicates --------------------------------------------------------------------------------------------

	@Test
	void theSameJobInTwoAlertsIsOnePostingAndAPastedJobIsCreditedAgain() {
		baselineDone();
		// The user pasted Socure's job from LinkedIn earlier, copied from a search page.
		UUID pasted = intake.intake(new PastedPosting(
				"https://www.linkedin.com/jobs/search/?currentJobId=4493202067&geoId=105214831", "Software Engineer II",
				"Socure Inc", "Bengaluru, Karnataka", null, null, DESCRIPTION)).postingId();
		mailbox.add(AlertMessages.fixture("<li-a@linkedin.com>", AlertMessages.LINKEDIN_SENDER,
				RUN_1.minus(Duration.ofHours(5)), "linkedin-backend-bengaluru.html"));
		mailbox.add(AlertMessages.fixture("<li-b@linkedin.com>", AlertMessages.LINKEDIN_SENDER,
				RUN_1.minus(Duration.ofHours(1)), "linkedin-software-engineer.html"));

		SourceResult alerts = alerts(collect(RUN_1));

		// 12 jobs in the two digests, 3 of them in both; Socure's job is the pasted one.
		assertThat(alerts).isEqualTo(new SourceResult("alerts", 9, 8, 8, 0, 1, 0, false, null));
		assertThat(count("select count(*) from sourcing_posting_source where source_name = 'linkedin'")).isEqualTo(9);
		assertThat(postingId("linkedin", "4493202067")).isEqualTo(pasted);
		assertThat(jdbc.queryForList("select source_name from sourcing_posting_source where posting_id = ?",
				String.class, pasted))
			.containsExactlyInAnyOrder("paste", "linkedin");
		assertThat(stage(pasted)).as("a duplicate leaves the stage unchanged").isEqualTo("NEW");

		// A third digest with a job already collected: credited once, counted as already seen.
		clock.set(RUN_2);
		mailbox.add(AlertMessages.linkedIn("<li-c@linkedin.com>", RUN_2.minus(Duration.ofHours(1)),
				List.<String[]>of(new String[] { "4458959260", "Software Engineer", "Ericsson", "Bengaluru" })));
		assertThat(alerts(collect(RUN_2))).isEqualTo(new SourceResult("alerts", 1, 0, 0, 1, 0, 0, false, null));
		assertThat(count("select count(*) from sourcing_posting_source where external_id = '4458959260'"))
			.isEqualTo(1);
	}

	// --- Store fails, bad login ----------------------------------------------------------------------------------

	@Test
	void aBatchPostgresRejectsConsumesNothingAndIsReadAgainNextRun() {
		baselineDone();
		mailbox.add(AlertMessages.fixture("<li-a@linkedin.com>", AlertMessages.LINKEDIN_SENDER,
				RUN_1.minus(Duration.ofHours(5)), "linkedin-backend-bengaluru.html"));
		// Received in a year Postgres' timestamptz cannot hold: its postings are rejected, and the whole batch with them.
		mailbox.add(AlertMessages.linkedIn("<li-bad@linkedin.com>", Instant.parse("+300000-01-01T00:00:00Z"),
				List.<String[]>of(new String[] { "4099999999", "Java Developer", "Acme Labs", "Kochi" })));

		SourceResult failed = alerts(collect(RUN_1));

		assertThat(failed.succeeded()).isFalse();
		assertThat(count("select count(*) from sourcing_alert_message")).isZero();
		assertThat(count("select count(*) from sourcing_posting_source where source_name = 'linkedin'")).isZero();

		mailbox.remove("<li-bad@linkedin.com>");
		clock.set(RUN_2);
		SourceResult again = alerts(collect(RUN_2));

		assertThat(mailbox.calls().getLast()).as("nothing was consumed").isEmpty();
		// Received 29 hours before this Run: stored, but too old to be eligible.
		assertThat(again).isEqualTo(new SourceResult("alerts", 6, 6, 0, 0, 0, 0, false, null));
		assertThat(jdbc.queryForList("select message_id from sourcing_alert_message", String.class))
			.containsExactly("<li-a@linkedin.com>");
	}

	@Test
	void aRefusedLoginFailsOnlyTheAlertsRowWithAMessageNamingTheEnvFile() {
		http.respond(JOBICY_FEED, 200, Fixtures.read("jobicy/it-day1.json"));
		mailbox.failWith(new MailboxException("Gmail refused the login: check IMAP_USERNAME and IMAP_APP_PASSWORD in"
				+ " .env (an app password from a Google account with 2-Step Verification, not the account password)"));

		CollectionReport report = collect(RUN_1);

		SourceResult alerts = alerts(report);
		assertThat(alerts.succeeded()).isFalse();
		assertThat(alerts.error()).startsWith("Gmail refused the login").contains(".env");
		assertThat(alerts.baseline()).isFalse();
		assertThat(report.sources()).filteredOn(source -> source.source().equals("jobicy"))
			.singleElement()
			.isEqualTo(new SourceResult("jobicy", 30, 30, 0, 0, 0, 0, true, null));
		assertThat(jdbc.queryForList("select source_key from sourcing_source_baseline order by 1", String.class))
			.containsExactly("infopark", "jobicy");
	}

	// --- No links followed, watch list ---------------------------------------------------------------------------

	@Test
	void collectingAlertsFollowsNoLinkAndQueuesEachNewCompanyForTheNameGuessProbe() {
		baselineDone();
		mailbox.add(AlertMessages.linkedIn("<li-1@linkedin.com>", RUN_1.minus(Duration.ofHours(2)),
				List.<String[]>of(new String[] { "4012345678", "Java Backend Developer", "Acme Labs", "Kochi, Kerala" })));
		mailbox.add(AlertMessages.fixture("<n-1@naukri.com>", AlertMessages.NAUKRI_SENDER,
				RUN_1.minus(Duration.ofHours(1)), "naukri-recommended.html"));

		collect(RUN_1);

		assertThat(http.requested()).extracting(URI::getHost)
			.as("only the other sources' own endpoints")
			.allSatisfy(host -> assertThat(host).isIn("himalayas.app", "jobicy.com", "infopark.in"))
			.noneSatisfy(host -> assertThat(host).containsAnyOf("linkedin", "naukri", "indeed", "ambitionbox"));
		assertThat(jdbc.queryForMap("select company, probed_at from sourcing_watchlist_probe"
				+ " where normalized_company = 'acme labs'"))
			.containsEntry("company", "Acme Labs")
			.containsEntry("probed_at", null);
		assertThat(count("select count(*) from sourcing_watchlist_probe")).as("Acme and the Naukri companies")
			.isGreaterThan(10);
		assertThat(count("select count(*) from sourcing_watchlist_company")).as("no board link in an alert").isZero();
	}

	@Test
	void aWatchListFailureIsOnlyLogged() {
		baselineDone();
		http.respond(JOBICY_FEED, 200, Fixtures.read("jobicy/it-day1.json"));
		doThrow(new IllegalStateException("watch list down")).when(watchList).notice(any(NormalizedPosting.class));
		mailbox.add(AlertMessages.linkedIn("<li-1@linkedin.com>", RUN_1.minus(Duration.ofHours(2)),
				List.<String[]>of(new String[] { "4012345678", "Java Backend Developer", "Acme Labs", "Kochi, Kerala" })));

		UUID run = runs.startFull(RunTrigger.MANUAL).orElseThrow();
		await(() -> count("select count(*) from pipeline_run where id = ? and status <> 'RUNNING'", run) == 1);

		verify(watchList).notice(any(NormalizedPosting.class));
		assertThat(jdbc.queryForObject("select status from pipeline_run where id = ?", String.class, run))
			.isNotEqualTo("FAILED");
		assertThat(jdbc.queryForList("select source_name || ' ' || fetched || ' ' || new_postings || ' ' || eligible"
				+ " || ' ' || coalesce(error, 'ok') from pipeline_run_source where run_id = ? and source_name <> 'himalayas'"
				+ " order by source_name", String.class, run))
			.containsExactly("alerts 1 1 1 ok", "infopark 0 0 0 ok", "jobicy 30 30 0 ok");
		assertThat(count("select count(*) from pipeline_run_source where run_id = ? and source_name = 'himalayas'", run))
			.isEqualTo(1);
		assertThat(count("select count(*) from sourcing_alert_message")).isEqualTo(1);
		assertThat(count("select count(*) from sourcing_watchlist_probe")).isZero();
	}

	@Test
	void aPastedNaukriListingIsCreditedAgainByTheAlertWithTheSameJob() {
		baselineDone();
		UUID pasted = intake.intake(new PastedPosting(
				"https://www.naukri.com/jd/job-listings-software-developer-experion-kochi-thiruvananthapuram-4-to-9-years-181126017324?xp=4&src=jobsearchDesk&xid=12&uid=34",
				"Software Developer", "Experion Technologies", "Kochi", null, null, DESCRIPTION)).postingId();
		mailbox.add(AlertMessages.fixture("<n-1@naukri.com>", AlertMessages.NAUKRI_SENDER,
				RUN_1.minus(Duration.ofHours(3)), "naukri-recommended.html"));

		SourceResult alerts = alerts(collect(RUN_1));

		assertThat(alerts).isEqualTo(new SourceResult("alerts", 15, 14, 14, 0, 1, 0, false, null));
		assertThat(postingId("naukri", "181126017324")).isEqualTo(pasted);
		assertThat(jdbc.queryForList("select source_name from sourcing_posting_source where posting_id = ?",
				String.class, pasted))
			.containsExactlyInAnyOrder("paste", "naukri");
		assertThat(count("select count(*) from sourcing_posting where normalized_company like 'experion%'")).isEqualTo(1);
	}

	// --- Helpers -----------------------------------------------------------------------------------------------

	/** The alerts source has had its first sync, so new postings are judged on their own. */
	private void baselineDone() {
		jdbc.update("insert into sourcing_source_baseline (source_key, completed_at) values ('alerts', ?)",
				Timestamp.from(RUN_1.minus(Duration.ofDays(7))));
	}

	private CollectionReport collect(Instant runStart) {
		jdbc.update("update sourcing_watchlist_probe set probed_at = queued_at where probed_at is null");
		return collector.collect(runStart);
	}

	private static SourceResult alerts(CollectionReport report) {
		return report.sources()
			.stream()
			.filter(source -> source.source().equals("alerts"))
			.findFirst()
			.orElseThrow(() -> new AssertionError("no alerts row in " + report));
	}

	private void targeted(List<UUID> postingIds) {
		awaitNoRun();
		UUID run = runs.startTargeted(postingIds, RunTrigger.MANUAL);
		await(() -> count("select count(*) from pipeline_run where id = ? and status <> 'RUNNING'", run) == 1);
	}

	private UUID postingId(String sourceName, String externalId) {
		return jdbc.queryForObject("select posting_id from sourcing_posting_source where source_name = ?"
				+ " and external_id = ?", UUID.class, sourceName, externalId);
	}

	private String stage(UUID posting) {
		return jdbc.queryForObject("select stage from sourcing_posting where id = ?", String.class, posting);
	}

	private int count(String sql, Object... args) {
		Integer count = jdbc.queryForObject(sql, Integer.class, args);
		return count == null ? 0 : count;
	}

	private void awaitNoRun() {
		await(() -> count("select count(*) from pipeline_run where status = 'RUNNING'") == 0);
	}

	private static void await(BooleanSupplier condition) {
		Instant deadline = Instant.now().plus(WAIT);
		while (!condition.getAsBoolean()) {
			if (Instant.now().isAfter(deadline)) {
				throw new AssertionError("timed out");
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
			return new SettableClock(RUN_1);
		}

		@Bean
		@Primary
		SwitchableHttp switchableHttp() {
			return new SwitchableHttp();
		}

		@Bean
		@Primary
		FakeMailboxPort fakeMailboxPort() {
			return new FakeMailboxPort();
		}

	}

}

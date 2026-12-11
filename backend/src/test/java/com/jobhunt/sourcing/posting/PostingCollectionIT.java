package com.jobhunt.sourcing.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import javax.sql.DataSource;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.platform.SettableClock;
import com.jobhunt.platform.http.FakeOutboundHttp;
import com.jobhunt.platform.http.SwitchableHttp;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.sourcing.CollectionReport;
import com.jobhunt.sourcing.CollectionReport.SourceResult;
import com.jobhunt.sourcing.DropReason;
import com.jobhunt.sourcing.IllegalStageTransitionException;
import com.jobhunt.sourcing.PostingClaims;
import com.jobhunt.sourcing.PostingCollector;
import com.jobhunt.sourcing.PostingForScoring;
import com.jobhunt.sourcing.PostingCredit;
import com.jobhunt.sourcing.PostingDetail;
import com.jobhunt.sourcing.PostingPage;
import com.jobhunt.sourcing.PostingQueries;
import com.jobhunt.sourcing.PostingSearch;
import com.jobhunt.sourcing.PostingStages;
import com.jobhunt.sourcing.PostingStages.RecordedFailure;
import com.jobhunt.sourcing.PostingView;
import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.sourcing.Stage;
import com.jobhunt.sourcing.source.Fixtures;
import com.jobhunt.sourcing.source.HimalayasJobSource;
import com.jobhunt.sourcing.source.HimalayasTestSources;
import com.jobhunt.sourcing.source.InfoparkJobSource;
import com.jobhunt.sourcing.source.InfoparkTestSources;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The posting store end to end against Postgres, with saved Himalayas, Jobicy and Infopark responses served by
 * {@link FakeOutboundHttp} (no request reaches a real host) and a settable platform clock. Covers every row of the
 * story 3 I/O matrix, and story 4's storage rows: published contacts.
 * <p>
 * Day 1 runs at {@link #DAY_1} and is each source's baseline; day 2 runs 24h later with the day-2 fixtures. Infopark
 * serves an empty list unless a test says otherwise. The Himalayas and Infopark beans are replaced by ones without
 * their 1-second pause between requests.
 */
@SpringBootTest(properties = PostingCollectionIT.OVERRIDE_BEANS)
@Import({ TestcontainersConfiguration.class, PostingCollectionIT.FakesConfig.class })
class PostingCollectionIT {

	/** 2026-11-03 08:00 IST. */
	static final Instant DAY_1 = Instant.parse("2026-11-03T02:30:00Z");

	/** 2026-11-04 08:00 IST. */
	static final Instant DAY_2 = DAY_1.plus(Duration.ofDays(1));

	static final String OVERRIDE_BEANS = "spring.main.allow-bean-definition-overriding=true";

	private static final String JOBICY_FEED = "https://jobicy.com/api/jobs?count=100&industry=engineering";

	private static final String INFOPARK_LIST = "https://infopark.in/companies-job?page=";

	private static final String INFOPARK_DETAILS = "https://infopark.in/company-jobs/details/";

	private static final String ACME = "https://himalayas.app/companies/acme-payments/jobs/java-backend-developer-9001";

	@Autowired
	private PostingCollector collector;

	@Autowired
	private PostingStages stages;

	@Autowired
	private SettableClock clock;

	@Autowired
	private SwitchableHttp switchableHttp;

	@Autowired
	private CandidateProfile profile;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private PostingClaims claims;

	@Autowired
	private PostingQueries queries;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private PlatformTransactionManager transactionManager;

	private FakeOutboundHttp http;

	@BeforeEach
	void startWithAnEmptyStore() {
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, contacts_contact, contacts_posting_state,"
				+ " contacts_suppressed_value, scoring_score,"
				+ " sourcing_posting_contact, sourcing_posting_source, sourcing_posting,"
				+ " sourcing_source_baseline");
		http = new FakeOutboundHttp();
		switchableHttp.use(http);
		clock.set(DAY_1);
		http.respond(INFOPARK_LIST + 1, 200, Fixtures.read("infopark/list-empty.html"));
	}

	@Test
	void theFirstCollectionOfEachSourceIsItsBaseline() {
		serveDay1();

		CollectionReport report = collector.collect(DAY_1);

		assertThat(result(report, "jobicy")).isEqualTo(new SourceResult("jobicy", 30, 30, 0, 0, 0, 0, true, null));
		assertThat(result(report, "himalayas")).isEqualTo(new SourceResult("himalayas", 9, 9, 0, 0, 0, 0, true, null));
		assertThat(result(report, "infopark")).as("an empty list is a successful baseline")
			.isEqualTo(new SourceResult("infopark", 0, 0, 0, 0, 0, 0, true, null));
		assertThat(count("select count(*) from sourcing_posting where stage = 'DROPPED' and drop_reason = 'STALE'"))
			.isEqualTo(39);
		assertThat(count("select count(*) from sourcing_posting")).isEqualTo(39);
		assertThat(jdbc.queryForList("select source_key from sourcing_source_baseline order by 1", String.class))
			.containsExactly("himalayas", "infopark", "jobicy");
		assertThat(jdbc.queryForObject("select completed_at from sourcing_source_baseline where source_key = 'jobicy'",
				Instant.class)).isEqualTo(DAY_1);
	}

	@Test
	void aCollectionADayLaterStoresOnlyPostingsNewToTheStore() {
		collectDay1();
		clock.set(DAY_2);
		serveDay2();

		CollectionReport report = collector.collect(DAY_2);

		// Himalayas: the 9 day-1 jobs again, the Acme job, and an unseen job last updated 5 days ago.
		assertThat(result(report, "himalayas")).isEqualTo(new SourceResult("himalayas", 11, 2, 2, 9, 0, 0, false, null));
		// Jobicy: the 30 day-1 jobs again, a 3h-old job, a 30h-old job, the Acme job and two bad records.
		assertThat(result(report, "jobicy")).isEqualTo(new SourceResult("jobicy", 33, 2, 1, 30, 1, 2, false, null));
		assertThat(count("select count(*) from sourcing_posting")).isEqualTo(39 + 4);
		assertThat(count("select count(*) from sourcing_posting_source")).isEqualTo(39 + 5);

		assertThat(stageOf("jobicy", "200031")).as("published 3h before the run").isEqualTo("NEW");
		assertThat(stageOf("jobicy", "200032")).as("published 30h before the run").isEqualTo("DROPPED");
		assertThat(dropReasonOf("jobicy", "200032")).isEqualTo("STALE");
		assertThat(stageOf("himalayas", "https://himalayas.app/companies/yipitdata/jobs/java-backend-engineer-2026"))
			.as("UPDATED: a 5-day-old pubDate does not count, only first_seen")
			.isEqualTo("NEW");
		assertThat(count("select count(*) from sourcing_posting_source s join sourcing_posting_source t"
				+ " on s.posting_id = t.posting_id where s.source_name = 'jobicy' and s.external_id = '200031'"))
			.as("a fresh posting has one source row")
			.isEqualTo(1);

		// Every stored posting carries what later steps and the UI rely on, and day-1 first_seen_at is unchanged.
		assertThat(count("select count(*) from sourcing_posting p where p.url <> '' and p.company <> ''"
				+ " and p.title <> '' and p.work_mode = 'REMOTE' and p.location = 'Remote' and p.first_seen_at is not null"
				+ " and exists (select 1 from sourcing_posting_source s where s.posting_id = p.id and s.source_url <> '')"))
			.isEqualTo(43);
		assertThat(count("select count(*) from sourcing_posting where first_seen_at = ?", java.sql.Timestamp.from(DAY_1))).isEqualTo(39);
		assertThat(count("select count(*) from sourcing_posting where first_seen_at = ?", java.sql.Timestamp.from(DAY_2))).isEqualTo(4);
	}

	@Test
	void aCrossSourceDuplicateIsCreditedToTheCanonicalPosting() {
		collectDay1();
		clock.set(DAY_2);
		serveDay2();

		collector.collect(DAY_2);

		UUID acme = postingId("himalayas", ACME);
		assertThat(postingId("jobicy", "200033")).isEqualTo(acme);
		assertThat(jdbc.queryForList("select source_name || ' ' || source_url from sourcing_posting_source"
				+ " where posting_id = ? order by source_name", String.class, acme))
			.containsExactly(
					"himalayas https://himalayas.app/companies/acme-payments/jobs/java-backend-developer-9001",
					"jobicy https://jobicy.com/jobs/200033-java-backend-developer");
		Map<String, Object> posting = jdbc.queryForMap("select * from sourcing_posting where id = ?", acme);
		assertThat(posting).containsEntry("stage", "NEW")
			.containsEntry("company", "Acme Payments Pvt. Ltd.")
			.containsEntry("normalized_company", "acme payments")
			.containsEntry("normalized_title", "java backend developer");
	}

	@Test
	void aDuplicateWithTheDescriptionTheCanonicalPostingLacksAttachesIt() {
		collectDay1();
		clock.set(DAY_2);
		serveHimalayas("himalayas/it-day2-page1.json");
		serveJobicy("jobicy/it-day1.json");
		collector.collect(DAY_2);
		UUID acme = postingId("himalayas", ACME);
		jdbc.update("update sourcing_posting set description = null where id = ?", acme);
		assertThat(stages.advanceStage(acme, Stage.NEW, Stage.PRELIM_SCORED)).isTrue();

		clock.set(DAY_2.plusSeconds(3600));
		serveJobicy("jobicy/it-day2.json");
		collector.collect(DAY_2.plusSeconds(3600));

		assertThat(jdbc.queryForMap("select stage, description from sourcing_posting where id = ?", acme))
			.containsEntry("stage", "NEW")
			.containsEntry("description", "ACME Payments Private Limited: JAVA BACKEND DEVELOPER.");
	}

	@Test
	void aDuplicateOfAPostingFirstSeen29DaysEarlierIsCredited() {
		UUID acme = acmeFirstSeenOnDay2();
		Instant later = DAY_2.plus(Duration.ofDays(29));
		clock.set(later);
		serveJobicy("jobicy/it-day2.json");

		SourceResult jobicy = result(collector.collect(later), "jobicy");

		assertThat(jobicy.duplicates()).isEqualTo(1);
		assertThat(postingId("jobicy", "200033")).isEqualTo(acme);
	}

	@Test
	void aDuplicateOfAPostingFirstSeen31DaysEarlierIsANewPosting() {
		UUID acme = acmeFirstSeenOnDay2();
		Instant later = DAY_2.plus(Duration.ofDays(31));
		clock.set(later);
		serveJobicy("jobicy/it-day2.json");

		SourceResult jobicy = result(collector.collect(later), "jobicy");

		assertThat(jobicy.duplicates()).isZero();
		UUID second = postingId("jobicy", "200033");
		assertThat(second).isNotEqualTo(acme);
		assertThat(stageAndReason(second)).as("published a month before this run").containsExactly("DROPPED", "STALE");
		assertThat(stageAndReason(acme)).containsExactly("NEW", null);
		assertThat(count("select count(*) from sourcing_posting_source where posting_id = ?", acme)).isEqualTo(1);
	}

	@Test
	void aDuplicateOfAStaleCanonicalPostingLeavesItStale() {
		serveHimalayas("himalayas/it-day2-page1.json");
		serveJobicy("jobicy/it-day1.json");
		collector.collect(DAY_1);
		UUID acme = postingId("himalayas", ACME);
		assertThat(stageAndReason(acme)).as("stored during the Himalayas baseline").containsExactly("DROPPED", "STALE");
		clock.set(DAY_2);
		serveJobicy("jobicy/it-day2.json");

		SourceResult jobicy = result(collector.collect(DAY_2), "jobicy");

		assertThat(jobicy.duplicates()).isEqualTo(1);
		assertThat(postingId("jobicy", "200033")).isEqualTo(acme);
		assertThat(stageAndReason(acme)).containsExactly("DROPPED", "STALE");
	}

	@Test
	void aBatchPostgresRejectsStoresNothingFromThatSource() {
		// Page 1 plus a job dated beyond timestamptz's range: rows before it are inserted, then the batch fails.
		serveHimalayas("himalayas/it-rejected-by-store.json");
		serveJobicy("jobicy/it-day1.json");

		CollectionReport report = collector.collect(DAY_1);

		SourceResult himalayas = result(report, "himalayas");
		assertThat(himalayas.error()).isNotNull();
		assertThat(himalayas.succeeded()).isFalse();
		assertThat(count("select count(*) from sourcing_posting_source where source_name = 'himalayas'")).isZero();
		assertThat(count("select count(*) from sourcing_posting where url like 'https://himalayas.app/%'")).isZero();
		assertThat(result(report, "jobicy")).isEqualTo(new SourceResult("jobicy", 30, 30, 0, 0, 0, 0, true, null));
		assertThat(count("select count(*) from sourcing_posting")).isEqualTo(30);
		assertThat(jdbc.queryForList("select source_key from sourcing_source_baseline order by 1", String.class))
			.containsExactly("infopark", "jobicy");
	}

	@Test
	void theSameSourceJobAgainIsCountedAsAlreadySeen() {
		collectDay1();
		clock.set(DAY_1.plusSeconds(3600));

		CollectionReport again = collector.collect(DAY_1.plusSeconds(3600));

		assertThat(result(again, "jobicy")).isEqualTo(new SourceResult("jobicy", 30, 0, 0, 30, 0, 0, false, null));
		assertThat(result(again, "himalayas")).isEqualTo(new SourceResult("himalayas", 9, 0, 0, 9, 0, 0, false, null));
		assertThat(count("select count(*) from sourcing_posting")).isEqualTo(39);
		assertThat(count("select count(*) from sourcing_posting_source")).isEqualTo(39);
	}

	@Test
	void aSourceThatIsDownIsReportedAndRecordsNoBaselineWhileTheOthersAreCollected() {
		serveDay1();
		http.respond(himalayasSearch(profile.searchTerms().getFirst(), "country=IN", 1), 503, "Service Unavailable");

		CollectionReport report = collector.collect(DAY_1);

		SourceResult himalayas = result(report, "himalayas");
		assertThat(himalayas.succeeded()).isFalse();
		assertThat(himalayas.error()).contains("HTTP 503");
		assertThat(himalayas.baseline()).isFalse();
		assertThat(himalayas.inserted()).isZero();
		assertThat(result(report, "jobicy")).isEqualTo(new SourceResult("jobicy", 30, 30, 0, 0, 0, 0, true, null));
		assertThat(jdbc.queryForList("select source_key from sourcing_source_baseline order by 1", String.class))
			.containsExactly("infopark", "jobicy");
		assertThat(count("select count(*) from sourcing_posting_source where source_name = 'himalayas'")).isZero();

		// Once Himalayas answers, its first successful collection is the baseline.
		serveDay1();
		clock.set(DAY_1.plusSeconds(3600));
		SourceResult recovered = result(collector.collect(DAY_1.plusSeconds(3600)), "himalayas");
		assertThat(recovered).isEqualTo(new SourceResult("himalayas", 9, 9, 0, 0, 0, 0, true, null));
	}

	@Test
	void badJsonFromOneSourceLeavesTheOthersResultsIntact() {
		serveDay1();
		http.respond(JOBICY_FEED, 200, "{\"jobs\": [");

		CollectionReport report = collector.collect(DAY_1);

		assertThat(result(report, "jobicy").error()).contains("not JSON");
		assertThat(result(report, "himalayas").succeeded()).isTrue();
		assertThat(count("select count(*) from sourcing_posting")).isEqualTo(9);
		assertThat(jdbc.queryForList("select source_key from sourcing_source_baseline order by 1", String.class))
			.containsExactly("himalayas", "infopark");
	}

	@Test
	void infoparkPostingsAreStoredWithTheirPublishedContacts() {
		collectDay1();
		clock.set(DAY_2);
		serveDay2();
		serveInfopark();
		http.respond(INFOPARK_DETAILS + "59/26576", 500, "Server Error");

		SourceResult infopark = result(collector.collect(DAY_2), "infopark");

		// Five rows inside 48h on page 1, one of whose detail pages fails; page 2 is older and has no detail fetches.
		assertThat(infopark).isEqualTo(new SourceResult("infopark", 4, 4, 2, 0, 0, 1, false, null));
		assertThat(stageOf("infopark", "26584")).as("dated yesterday: its IST end of day is within 24h").isEqualTo("NEW");
		assertThat(stageAndReason(postingId("infopark", "26540"))).as("dated two days ago")
			.containsExactly("DROPPED", "STALE");
		assertThat(contactsOf("infopark", "26584")).containsExactly("EMAIL hr@simelabs.com infopark",
				"PHONE 04844874290 infopark");
		assertThat(contactsOf("infopark", "26540")).as("a stale posting keeps its contacts too")
			.containsExactly("EMAIL hr@oleovista.com infopark", "PHONE +919539494809 infopark");
		assertThat(contactsOf("infopark", "26577")).containsExactly("EMAIL careers@zoiteckh.com infopark",
				"EMAIL hrmanager@zoiteckh.com infopark", "PHONE +917306892494 infopark");
		assertThat(contactsOf("infopark", "26539")).as("no contacts published").isEmpty();
		assertThat(count("select count(*) from sourcing_posting_contact where first_seen_at = ?",
				java.sql.Timestamp.from(DAY_2))).isEqualTo(7);
		Map<String, Object> posting = jdbc.queryForMap("select * from sourcing_posting where id = ?",
				postingId("infopark", "26584"));
		assertThat(posting).containsEntry("work_mode", "UNKNOWN")
			.containsEntry("location", "Infopark, Kochi")
			.containsEntry("date_semantic", "DATE_ONLY")
			.containsEntry("url", INFOPARK_DETAILS + "378/26584");

		// The next Run: the stored jobs are already seen and their contacts are not stored again; the job whose
		// detail page failed is retried.
		Instant later = DAY_2.plusSeconds(3600);
		clock.set(later);
		http.respond(INFOPARK_DETAILS + "59/26576", 200, Fixtures.read("infopark/detail-no-contacts.html"));
		http.respond(INFOPARK_DETAILS + "378/26584", 200, Fixtures.read("infopark/detail-26584.html")
			.replace("<span>hr@simelabs.com</span>", "<span>hr@simelabs.com</span><br><span>jobs@simelabs.com</span>"));

		SourceResult again = result(collector.collect(later), "infopark");

		assertThat(again).isEqualTo(new SourceResult("infopark", 5, 1, 1, 4, 0, 0, false, null));
		assertThat(count("select count(*) from sourcing_posting_contact")).isEqualTo(7);
		assertThat(contactsOf("infopark", "26584")).as("an already-seen posting's new contacts are not looked at")
			.containsExactly("EMAIL hr@simelabs.com infopark", "PHONE 04844874290 infopark");
	}

	@Test
	void anInfoparkDuplicateAddsOnlyTheContactsItsCanonicalPostingLacks() {
		collectDay1();
		UUID sap = canonicalPosting("Simelabs - An Astek Company", "Senior SAP ERP Consultant", "li-1");
		UUID backend = canonicalPosting("Oleovista Solutions Private Limited", "Backend Developer -Python", "li-2");
		jdbc.update("insert into sourcing_posting_contact (id, posting_id, source_name, kind, value, first_seen_at)"
				+ " values (?, ?, 'linkedin', 'EMAIL', 'hr@oleovista.com', ?)", UUID.randomUUID(), backend,
				java.sql.Timestamp.from(DAY_1));
		clock.set(DAY_2);
		serveDay2();
		serveInfopark();

		SourceResult infopark = result(collector.collect(DAY_2), "infopark");

		assertThat(infopark.duplicates()).isEqualTo(2);
		assertThat(postingId("infopark", "26584")).isEqualTo(sap);
		assertThat(postingId("infopark", "26540")).isEqualTo(backend);
		assertThat(contactsByPosting(sap)).as("the canonical posting had none")
			.containsExactly("EMAIL hr@simelabs.com infopark", "PHONE 04844874290 infopark");
		assertThat(contactsByPosting(backend)).as("the email was already stored for it")
			.containsExactly("EMAIL hr@oleovista.com linkedin", "PHONE +919539494809 infopark");
		assertThat(stageAndReason(sap)).as("a duplicate leaves the stage unchanged").containsExactly("NEW", null);
	}

	@Test
	void stageChangesAreCompareAndSet() {
		UUID fresh = freshPosting();

		assertThat(stages.advanceStage(fresh, Stage.NEW, Stage.SCORED)).isTrue();
		assertThat(stages.advanceStage(fresh, Stage.NEW, Stage.SCORED)).as("the stage is already SCORED").isFalse();
		assertThat(stages.drop(fresh, Stage.NEW, DropReason.EXCLUDED)).isFalse();
		assertThat(stageAndReason(fresh)).containsExactly("SCORED", null);

		jdbc.update("update sourcing_posting set attempts = 2, last_error = 'boom' where id = ?", fresh);
		assertThat(stages.drop(fresh, Stage.SCORED, DropReason.BELOW_THRESHOLD)).isTrue();
		assertThat(stageAndReason(fresh)).containsExactly("DROPPED", "BELOW_THRESHOLD");
		assertThat(attemptsAndError(fresh)).as("kept by other transitions").containsExactly(2, "boom");

		assertThatThrownBy(() -> stages.advanceStage(fresh, Stage.DROPPED, Stage.NEW))
			.isInstanceOf(IllegalStageTransitionException.class)
			.hasMessageContaining("restore");
		assertThat(restoredAt(fresh)).isNull();
		assertThat(stages.restore(fresh)).as("Restore").isTrue();
		assertThat(stageAndReason(fresh)).containsExactly("NEW", null);
		assertThat(attemptsAndError(fresh)).as("Restore starts the attempts over").containsExactly(0, null);
		assertThat(restoredAt(fresh)).as("marked restored, from the platform clock").isEqualTo(clock.instant());
		assertThat(queries.restoredAwaitingScoreFirstSeenSince(DAY_1)).extracting(PostingView::id).containsExactly(fresh);
		assertThat(stages.advanceStage(fresh, Stage.NEW, Stage.PRELIM_SCORED)).isTrue();
		assertThat(restoredAt(fresh)).as("leaving NEW ends the Restore").isNull();
		assertThat(queries.restoredAwaitingScoreFirstSeenSince(DAY_1)).isEmpty();
		assertThat(stages.drop(fresh, Stage.PRELIM_SCORED, DropReason.USER_DISMISSED)).isTrue();
		assertThat(stages.restore(fresh)).isTrue();
		assertThat(stages.drop(fresh, Stage.NEW, DropReason.BELOW_THRESHOLD)).isTrue();
		assertThat(restoredAt(fresh)).as("a drop from NEW ends it too").isNull();
		assertThat(stages.restore(fresh)).isTrue();
		assertThat(stages.advanceStage(fresh, Stage.NEW, Stage.NEEDS_ATTENTION)).isTrue();
		assertThat(restoredAt(fresh)).as("so does NEEDS_ATTENTION").isNull();
		assertThat(stages.restore(fresh)).as("not dropped").isFalse();
		assertThat(stages.restore(UUID.randomUUID())).as("no such posting").isFalse();

		assertThat(stages.advanceStage(UUID.randomUUID(), Stage.NEW, Stage.SCORED)).as("no such posting").isFalse();
	}

	@Test
	void postingQueriesListByStageAndFirstSeenWindowAndReadCreditsInOneBatch() {
		collectDay1();
		clock.set(DAY_2);
		serveDay2();
		collector.collect(DAY_2);
		UUID acme = postingId("himalayas", ACME);
		UUID fresh = postingId("jobicy", "200031");

		List<PostingView> newOnDay2 = queries.firstSeenSince(List.of(Stage.NEW), DAY_2);
		assertThat(newOnDay2).extracting(PostingView::id).contains(fresh, acme);
		assertThat(newOnDay2).allSatisfy(posting -> {
			assertThat(posting.stage()).isEqualTo(Stage.NEW);
			assertThat(posting.firstSeenAt()).isAfterOrEqualTo(DAY_2);
		});
		assertThat(newOnDay2).extracting(PostingView::firstSeenAt).isSortedAccordingTo(java.util.Comparator.reverseOrder());
		assertThat(queries.firstSeenSince(List.of(Stage.NEW), DAY_2.plusSeconds(1))).as("first seen before the window")
			.isEmpty();
		assertThat(queries.firstSeenSince(List.of(Stage.SCORED), DAY_1)).isEmpty();
		assertThat(queries.firstSeenSince(List.of(), DAY_1)).isEmpty();
		List<PostingView> baseline = queries.droppedFirstSeenSince(DropReason.STALE, DAY_1);
		assertThat(baseline).isNotEmpty().allSatisfy(posting -> {
			assertThat(posting.stage()).isEqualTo(Stage.DROPPED);
			assertThat(posting.dropReason()).isEqualTo(DropReason.STALE);
		});
		assertThat(baseline).extracting(PostingView::firstSeenAt).contains(DAY_1);
		assertThat(queries.droppedFirstSeenSince(DropReason.STALE, DAY_2)).extracting(PostingView::firstSeenAt)
			.doesNotContain(DAY_1);
		assertThat(queries.droppedFirstSeenSince(DropReason.USER_DISMISSED, DAY_1)).isEmpty();

		Map<UUID, List<PostingCredit>> credits = queries.credits(List.of(acme, fresh, UUID.randomUUID()));
		assertThat(credits).containsOnlyKeys(acme, fresh);
		assertThat(credits.get(acme).get(1).externalId()).isEqualTo("200033");
		assertThat(credits.get(acme).stream()
			.map(credit -> new PostingCredit(credit.sourceName(), credit.sourceUrl(), credit.site()))
			.toList()).containsExactly(
				new PostingCredit("himalayas", "https://himalayas.app/companies/acme-payments/jobs/java-backend-developer-9001"),
				new PostingCredit("jobicy", "https://jobicy.com/jobs/200033-java-backend-developer"));
		assertThat(queries.credits(List.of())).isEmpty();

		PostingDetail detail = queries.find(acme).orElseThrow();
		assertThat(detail.posting().company()).isEqualTo("Acme Payments Pvt. Ltd.");
		assertThat(detail.posting().stage()).isEqualTo(Stage.NEW);
		assertThat(detail.posting().dropReason()).isNull();
		assertThat(detail.posting().firstSeenAt()).isEqualTo(DAY_2);
		assertThat(detail.posting().applyUrl()).isNotBlank();
		assertThat(detail.posting().restoredAt()).isNull();
		assertThat(queries.find(UUID.randomUUID())).isEmpty();
		assertThat(queries.stageOf(fresh)).contains(Stage.NEW);
		assertThat(queries.stageOf(UUID.randomUUID())).isEmpty();
	}

	/**
	 * The All jobs Run filter (story 20) over postings stored by a real collection: a source's postings first stored
	 * within a Run's window are the ones its report counted as new. (The test clock stands still, so a duplicate
	 * credited in the same Run shares the instant; {@code AllJobsIT} covers that case with distinct instants.)
	 */
	@Test
	void aSearchInARunsWindowFindsTheSourcesNewPostingsOfThatRun() {
		collectDay1();
		clock.set(DAY_2);
		serveDay2();
		CollectionReport report = collector.collect(DAY_2);

		PostingPage himalayas = queries.search(new PostingSearch(null, queries.creditNamesOf("himalayas"),
				new PostingSearch.Window(DAY_2, DAY_2), List.of()), 200);
		assertThat(himalayas.total()).isEqualTo(result(report, "himalayas").inserted()).isEqualTo(2);
		assertThat(himalayas.postings()).extracting(PostingView::id)
			.containsExactlyInAnyOrder(postingId("himalayas", ACME), postingId("himalayas",
					"https://himalayas.app/companies/yipitdata/jobs/java-backend-engineer-2026"));

		PostingPage jobicyDay1 = queries.search(new PostingSearch(null, queries.creditNamesOf("jobicy"),
				new PostingSearch.Window(DAY_1, DAY_1), List.of()), 200);
		assertThat(jobicyDay1.total()).as("the day-1 baseline, none of day 2").isEqualTo(30);
	}

	@Test
	void postingQueriesReturnTheWholeWindowNewestFirstSeenFirstWithNoCap() {
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, normalized_company, normalized_title, normalized_location,
				    first_seen_at, stage)
				select gen_random_uuid(), 'https://example.com/' || n, 'https://example.com/' || n, 'Company ' || n,
				    'Java Developer', 'UNKNOWN', 'Kochi', '{}', 'PUBLISHED', 'company ' || n, 'java developer', 'kochi',
				    ?::timestamptz + make_interval(secs => n), 'SCORED'
				from generate_series(1, 205) n""", java.sql.Timestamp.from(DAY_1));

		List<PostingView> listed = queries.firstSeenSince(List.of(Stage.SCORED, Stage.PRELIM_SCORED), DAY_1);

		assertThat(listed).as("the inbox sorts by score and cuts to 200 itself").hasSize(205);
		assertThat(listed.getFirst().company()).isEqualTo("Company 205");
		assertThat(listed).extracting(PostingView::firstSeenAt).isSortedAccordingTo(java.util.Comparator.reverseOrder());
	}

	@Test
	void illegalTransitionsAreRejectedAndChangeNothing() {
		UUID fresh = freshPosting();
		assertThat(stages.advanceStage(fresh, Stage.NEW, Stage.PRELIM_SCORED)).isTrue();

		assertThatThrownBy(() -> stages.advanceStage(fresh, Stage.PRELIM_SCORED, Stage.NEW))
			.isInstanceOf(IllegalStageTransitionException.class);
		assertThatThrownBy(() -> stages.advanceStage(fresh, Stage.PRELIM_SCORED, Stage.DROPPED))
			.isInstanceOf(IllegalStageTransitionException.class);
		assertThatThrownBy(() -> stages.drop(fresh, Stage.APPLIED, DropReason.USER_DISMISSED))
			.isInstanceOf(IllegalStageTransitionException.class);
		assertThat(stageAndReason(fresh)).containsExactly("PRELIM_SCORED", null);
	}

	@Test
	void attachFullDescriptionMovesPrelimScoredBackToNewOnce() {
		UUID fresh = freshPosting();
		assertThat(stages.attachFullDescription(fresh, "Another text")).as("it already has a description").isFalse();
		jdbc.update("update sourcing_posting set description = null where id = ?", fresh);
		assertThat(stages.advanceStage(fresh, Stage.NEW, Stage.PRELIM_SCORED)).isTrue();

		assertThat(stages.attachFullDescription(fresh, "The full text")).isTrue();
		assertThat(stages.attachFullDescription(fresh, "Later text")).isFalse();

		assertThat(jdbc.queryForMap("select stage, description from sourcing_posting where id = ?", fresh))
			.containsEntry("stage", "NEW")
			.containsEntry("description", "The full text");
	}

	@Test
	void newPostingIdsListOnlyNewPostingsOldestFirst() {
		UUID fresh = freshPosting();
		List<UUID> all = claims.newPostingIds(1000);
		assertThat(all).contains(fresh)
			.hasSize(count("select count(*) from sourcing_posting where stage = 'NEW'"))
			.isEqualTo(jdbc.queryForList("select id from sourcing_posting where stage = 'NEW' order by first_seen_at, id",
					UUID.class));
		assertThat(claims.newPostingIds(1)).containsExactly(all.getFirst());

		List<UUID> stale = jdbc.queryForList("select id from sourcing_posting where stage = 'DROPPED' order by id limit 2",
				UUID.class);
		jdbc.update("update sourcing_posting set stage = 'NEW', drop_reason = null, first_seen_at = ? where id = ?",
				java.sql.Timestamp.from(DAY_1), stale.getLast());
		stages.advanceStage(fresh, Stage.NEW, Stage.SCORED);
		assertThat(claims.newPostingIds(List.of(fresh, stale.getFirst(), UUID.randomUUID(), stale.getLast())))
			.as("of the given ids, the NEW ones").containsExactly(stale.getLast());
		assertThat(claims.newPostingIds(List.of())).isEmpty();
	}

	@Test
	void claimNewLocksANewPostingInsideTheCallersTransaction() throws Exception {
		UUID fresh = freshPosting();
		TransactionTemplate tx = new TransactionTemplate(transactionManager);

		assertThatThrownBy(() -> claims.claimNew(fresh)).isInstanceOf(IllegalTransactionStateException.class);
		Optional<PostingForScoring> claimed = tx.execute(status -> claims.claimNew(fresh));
		assertThat(claimed).hasValueSatisfying(posting -> {
			assertThat(posting.id()).isEqualTo(fresh);
			assertThat(posting.title()).isNotBlank();
			assertThat(posting.company()).isNotBlank();
			assertThat(posting.workMode()).isEqualTo(WorkMode.REMOTE);
			assertThat(posting.attempts()).isZero();
			assertThat(posting.restored()).isFalse();
		});

		try (Connection other = dataSource.getConnection()) {
			other.setAutoCommit(false);
			try (PreparedStatement lock = other.prepareStatement("select 1 from sourcing_posting where id = ? for update")) {
				lock.setObject(1, fresh);
				lock.executeQuery().close();
				assertThat(claim(tx, fresh)).as("locked by another transaction").isEmpty();
			}
			finally {
				other.rollback();
			}
		}
		assertThat(claim(tx, fresh)).as("free again").isPresent();

		stages.advanceStage(fresh, Stage.NEW, Stage.SCORED);
		assertThat(claim(tx, fresh)).as("no longer NEW").isEmpty();
		assertThat(claim(tx, UUID.randomUUID())).isEmpty();
	}

	@Test
	void theThirdRecordedFailureMovesThePostingToNeedsAttention() {
		UUID fresh = freshPosting();

		assertThat(stages.recordFailure(fresh, Stage.NEW, "boom 1")).contains(new RecordedFailure(1, Stage.NEW));
		assertThat(attemptsAndError(fresh)).containsExactly(1, "boom 1");
		assertThat(stages.recordFailure(fresh, Stage.SCORED, "wrong stage")).isEmpty();
		assertThat(stages.recordFailure(fresh, Stage.NEW, "boom 2")).contains(new RecordedFailure(2, Stage.NEW));
		assertThat(stages.recordFailure(fresh, Stage.NEW, "boom 3"))
			.contains(new RecordedFailure(3, Stage.NEEDS_ATTENTION));

		assertThat(stageAndReason(fresh)).containsExactly("NEEDS_ATTENTION", null);
		assertThat(attemptsAndError(fresh)).containsExactly(3, "boom 3");
		assertThat(stages.recordFailure(UUID.randomUUID(), Stage.NEW, "none")).isEmpty();
		assertThatThrownBy(() -> stages.recordFailure(fresh, Stage.NEEDS_ATTENTION, "terminal"))
			.isInstanceOf(IllegalStageTransitionException.class);
		assertThat(stages.advanceStage(fresh, Stage.NEEDS_ATTENTION, Stage.NEW)).as("Retry").isTrue();
		assertThat(attemptsAndError(fresh)).containsExactly(0, null);
	}

	private Optional<PostingForScoring> claim(TransactionTemplate tx, UUID id) {
		return tx.execute(status -> claims.claimNew(id));
	}

	/** Day 1 baseline, then day 2 with only Himalayas listing the Acme job (NEW); returns the Acme posting. */
	private UUID acmeFirstSeenOnDay2() {
		collectDay1();
		clock.set(DAY_2);
		serveHimalayas("himalayas/it-day2-page1.json");
		serveJobicy("jobicy/it-day1.json");
		collector.collect(DAY_2);
		return postingId("himalayas", ACME);
	}

	/** A Jobicy posting stored as NEW on day 2. */
	private UUID freshPosting() {
		collectDay1();
		clock.set(DAY_2);
		serveDay2();
		collector.collect(DAY_2);
		return postingId("jobicy", "200031");
	}

	private void collectDay1() {
		serveDay1();
		collector.collect(DAY_1);
	}

	private void serveDay1() {
		serveHimalayas("himalayas/search-page1.json");
		serveJobicy("jobicy/it-day1.json");
	}

	private void serveDay2() {
		serveHimalayas("himalayas/it-day2-page1.json");
		serveJobicy("jobicy/it-day2.json");
	}

	/** The first search term gets the fixtures; every other query gets an empty page. */
	private void serveHimalayas(String indiaPage1) {
		String empty = Fixtures.read("himalayas/empty.json");
		for (String term : profile.searchTerms()) {
			for (String scope : List.of("country=IN", "worldwide=true")) {
				http.respond(himalayasSearch(term, scope, 1), 200, empty);
				http.respond(himalayasSearch(term, scope, 2), 200, empty);
			}
		}
		String first = profile.searchTerms().getFirst();
		http.respond(himalayasSearch(first, "country=IN", 1), 200, Fixtures.read(indiaPage1));
		http.respond(himalayasSearch(first, "worldwide=true", 1), 200, Fixtures.read("himalayas/search-worldwide.json"));
	}

	private void serveJobicy(String fixture) {
		http.respond(JOBICY_FEED, 200, Fixtures.read(fixture));
	}

	private static String himalayasSearch(String term, String scope, int page) {
		return "https://himalayas.app/jobs/api/search?q=" + URLEncoder.encode(term, StandardCharsets.UTF_8).replace("+", "%20")
				+ "&" + scope + "&sort=recent&page=" + page;
	}

	/** Infopark's live page 1 and an older page 2, with every detail page of page 1. */
	private void serveInfopark() {
		http.respond(INFOPARK_LIST + 1, 200, Fixtures.read("infopark/list-page1.html"));
		http.respond(INFOPARK_LIST + 2, 200, Fixtures.read("infopark/list-page2-old.html"));
		http.respond(INFOPARK_DETAILS + "378/26584", 200, Fixtures.read("infopark/detail-26584.html"));
		http.respond(INFOPARK_DETAILS + "466/26577", 200, Fixtures.read("infopark/detail-26577.html"));
		http.respond(INFOPARK_DETAILS + "59/26576", 200, Fixtures.read("infopark/detail-no-contacts.html"));
		http.respond(INFOPARK_DETAILS + "566/26540", 200, Fixtures.read("infopark/detail-26540.html"));
		http.respond(INFOPARK_DETAILS + "566/26539", 200, Fixtures.read("infopark/detail-no-contacts.html"));
	}

	/**
	 * A NEW canonical posting from another source (an alert credited to LinkedIn), first seen on day 1, with the
	 * dedupe key of the Infopark job of that company and title, and no contacts.
	 */
	private UUID canonicalPosting(String company, String title, String externalId) {
		UUID id = UUID.randomUUID();
		String location = "Infopark, Kochi";
		jdbc.update("insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,"
				+ " location_restrictions, posted_at, date_semantic, description, normalized_company, normalized_title,"
				+ " normalized_location, first_seen_at, stage) values (?, ?, ?, ?, ?, 'ONSITE', ?, '{}', null,"
				+ " 'PUBLISHED', 'From the alert.', ?, ?, ?, ?, 'NEW')", id, "https://www.linkedin.com/jobs/view/" + externalId,
				"https://www.linkedin.com/jobs/view/" + externalId, company, title, location, Normalization.company(company),
				Normalization.title(title), Normalization.location(location, List.of()), java.sql.Timestamp.from(DAY_1));
		jdbc.update("insert into sourcing_posting_source (id, posting_id, source_name, source_url, external_id,"
				+ " posted_at, first_seen_at) values (?, ?, 'linkedin', ?, ?, null, ?)", UUID.randomUUID(), id,
				"https://www.linkedin.com/jobs/view/" + externalId, externalId, java.sql.Timestamp.from(DAY_1));
		return id;
	}

	private List<String> contactsOf(String source, String externalId) {
		return contactsByPosting(postingId(source, externalId));
	}

	private List<String> contactsByPosting(UUID postingId) {
		return jdbc.queryForList("select kind || ' ' || value || ' ' || source_name from sourcing_posting_contact"
				+ " where posting_id = ? order by kind, value", String.class, postingId);
	}

	private static SourceResult result(CollectionReport report, String source) {
		return report.sources()
			.stream()
			.filter(result -> result.source().equals(source))
			.findFirst()
			.orElseThrow(() -> new AssertionError("no result for " + source + " in " + report));
	}

	private int count(String sql, Object... args) {
		Integer count = jdbc.queryForObject(sql, Integer.class, args);
		return count == null ? 0 : count;
	}

	private UUID postingId(String source, String externalId) {
		return jdbc.queryForObject("select posting_id from sourcing_posting_source where source_name = ? and external_id = ?",
				UUID.class, source, externalId);
	}

	private String stageOf(String source, String externalId) {
		return jdbc.queryForObject("select stage from sourcing_posting where id = ?", String.class,
				postingId(source, externalId));
	}

	private String dropReasonOf(String source, String externalId) {
		return jdbc.queryForObject("select drop_reason from sourcing_posting where id = ?", String.class,
				postingId(source, externalId));
	}

	private Instant restoredAt(UUID id) {
		return jdbc.queryForObject("select restored_at from sourcing_posting where id = ?", Instant.class, id);
	}

	private List<Object> attemptsAndError(UUID id) {
		Map<String, Object> row = jdbc.queryForMap("select attempts, last_error from sourcing_posting where id = ?", id);
		return java.util.Arrays.asList(row.get("attempts"), row.get("last_error"));
	}

	private List<String> stageAndReason(UUID id) {
		Map<String, Object> row = jdbc.queryForMap("select stage, drop_reason from sourcing_posting where id = ?", id);
		return java.util.Arrays.asList((String) row.get("stage"), (String) row.get("drop_reason"));
	}

	/** Replaces the platform clock and HTTP client: a settable clock, and fakes swapped in per test. */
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

	}

}

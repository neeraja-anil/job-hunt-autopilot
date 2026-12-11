package com.jobhunt.contacts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import javax.sql.DataSource;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.pipeline.RunTrigger;
import com.jobhunt.pipeline.Runs;
import com.jobhunt.sourcing.ContactKind;
import com.jobhunt.sourcing.PostingClaims;
import com.jobhunt.sourcing.PostingForContacts;
import com.jobhunt.sourcing.PublishedPostingContact;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The contacts step in real Runs (story 8): real Postgres, the real scoring (keyword engine, no key) and contacts
 * services, and a collector that collects nothing, so each test inserts its own postings and published contacts.
 * Covers the step's rows of the I/O matrix; {@code ContactExtractorTest} covers the extraction rules.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, ContactsTestConfig.class })
class ContactsRunIT {

	private static final Duration WAIT = Duration.ofSeconds(60);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final String JAVA_DESCRIPTION = "Java 17, Spring Boot microservices, Kafka and PostgreSQL. 3-5 years.";

	/** The contacts step's run-wide row when every attempt succeeded. */
	private static final String CONTACTS_DONE = "CONTACTS null null null SUCCESS null";

	@Autowired
	private Runs runs;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private PostingClaims claims;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private ContactsTestConfig.SwitchableContacts switchable;

	@LocalServerPort
	private int port;

	private final HttpClient client = HttpClient.newHttpClient();

	@Autowired
	private com.jobhunt.platform.SettableClock clock;

	private int inserted;

	@BeforeEach
	void startEmpty() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, contacts_contact, contacts_posting_state,"
				+ " contacts_suppressed_value, scoring_score,"
				+ " sourcing_posting_contact, sourcing_posting_source, sourcing_posting");
		switchable.failWith(null);
		clock.set(ContactsTestConfig.NOW);
		inserted = 0;
	}

	@AfterEach
	void leaveNoRunActiveAndNoFailingWrites() {
		await("every Run to finish", () -> count("select count(*) from pipeline_run where status = 'RUNNING'") == 0);
		jdbc.execute("drop trigger if exists contacts_contact_fail on contacts_contact");
		jdbc.execute("drop function if exists contacts_contact_fail()");
	}

	@Test
	void anInfoparkPostingIsScoredThenItsPublishedContactsAreRecordedInOneRun() {
		UUID simelabs = posting("Java Backend Developer", "Simelabs", "NEW", JAVA_DESCRIPTION);
		published(simelabs, "infopark", "EMAIL", "hr@simelabs.com");
		published(simelabs, "infopark", "PHONE", "04844874290");

		UUID run = runFull();

		assertThat(stage(simelabs)).containsExactly("CONTACTS_READY", 0, null);
		assertThat(contacts(simelabs)).containsExactly("PUBLISHED infopark null hr@simelabs.com",
				"PUBLISHED infopark null 04844874290");
		assertThat(run(run)).containsEntry("status", "SUCCESS").containsEntry("error", null);
		assertThat(steps(run)).containsExactly("COLLECTION null null null SUCCESS null",
				"SCORING " + simelabs + " NEW SCORED SUCCESS null", "SCORING null null null SUCCESS engine KEYWORD",
				"CONTACTS " + simelabs + " SCORED CONTACTS_READY SUCCESS null", CONTACTS_DONE);
		assertThat(lastActivity(simelabs)).isEqualTo(ContactsTestConfig.NOW);
	}

	@Test
	void textContactsAreExtractedAfterThePublishedOnesAndADuplicateIsNotAddedAgain() {
		UUID acme = posting("Java Developer", "Acme", "SCORED",
				"Mail careers@acme.in or HR@Simelabs.com, or call +91 98470 12345 or 0484 487 4290. Posted 2026-11-03,"
						+ " CTC 1200000, PIN 682030, https://x.com/job/9847012346");
		published(acme, "infopark", "EMAIL", "hr@simelabs.com");
		published(acme, "infopark", "PHONE", "04844874290");

		runFull();

		assertThat(stage(acme)).containsExactly("CONTACTS_READY", 0, null);
		assertThat(contacts(acme)).containsExactly("PUBLISHED infopark null hr@simelabs.com",
				"PUBLISHED infopark null 04844874290", "EXTRACTED null null careers@acme.in",
				"EXTRACTED null null +919847012345");
	}

	@Test
	void aValueTheUserAlreadyEnteredIsNotRecordedAgain() {
		UUID acme = posting("Java Developer", "Acme", "SCORED", "Write to careers@acme.in or call 98470 12345.");
		jdbc.update("""
				insert into contacts_contact (id, posting_id, origin, name, email, phone, created_at, updated_at)
				values (gen_random_uuid(), ?, 'USER', 'Anu', 'Careers@Acme.in', '+919847012345', now(), now())""", acme);

		runFull();

		assertThat(stage(acme)).containsExactly("CONTACTS_READY", 0, null);
		assertThat(count("select count(*) from contacts_contact where posting_id = ?", acme)).isOne();
	}

	@Test
	void noContactsAtAllIsStillASuccess() {
		UUID none = posting("Java Developer", "Quietco", "SCORED", JAVA_DESCRIPTION);
		UUID noDescription = posting("Java Developer", "Blankco", "SCORED", null);

		UUID run = runFull();

		assertThat(stage(none)).containsExactly("CONTACTS_READY", 0, null);
		assertThat(stage(noDescription)).containsExactly("CONTACTS_READY", 0, null);
		assertThat(count("select count(*) from contacts_contact")).isZero();
		assertThat(count("select count(*) from contacts_posting_state")).as("no contact activity").isZero();
		assertThat(run(run)).containsEntry("status", "SUCCESS");
		assertThat(steps(run)).contains("CONTACTS " + none + " SCORED CONTACTS_READY SUCCESS null", CONTACTS_DONE);
	}

	@Test
	void onlyScoredPostingsAreProcessed() {
		UUID prelim = posting("Java Developer", "Prelimco", "PRELIM_SCORED", null);
		UUID ready = posting("Java Developer", "Readyco", "CONTACTS_READY", "careers@readyco.in");
		UUID dropped = posting("Java Developer", "Droppedco", "DROPPED", "careers@droppedco.in");
		published(prelim, "infopark", "EMAIL", "hr@prelimco.in");

		UUID run = runFull();

		assertThat(stage(prelim)).containsExactly("PRELIM_SCORED", 0, null);
		assertThat(stage(ready)).containsExactly("CONTACTS_READY", 0, null);
		assertThat(stage(dropped)).containsExactly("DROPPED", 0, null);
		assertThat(count("select count(*) from contacts_contact")).isZero();
		assertThat(steps(run)).filteredOn(step -> step.startsWith("CONTACTS")).containsExactly(CONTACTS_DONE);
	}

	@Test
	void aFailedWriteCountsAnAttemptAndTheThirdNeedsAttention() {
		UUID failing = posting("Java Developer", "Failco", "SCORED", "Mail boom@fail.test today.");
		UUID next = posting("Java Developer", "Nextco", "SCORED", "Mail careers@nextco.in today.");
		failInsertsOf("boom@fail.test");

		UUID first = runFull();

		assertThat(stage(failing)).startsWith("SCORED", 1);
		assertThat(lastError(failing)).startsWith("Recording contacts failed: ").contains("contacts write failed");
		assertThat(count("select count(*) from contacts_contact where posting_id = ?", failing)).isZero();
		assertThat(count("select count(*) from contacts_posting_state where posting_id = ?", failing))
			.as("rolled back with the contacts").isZero();
		assertThat(stage(next)).as("the step went on").containsExactly("CONTACTS_READY", 0, null);
		assertThat(run(first)).containsEntry("status", "PARTIAL")
			.containsEntry("error", "Contacts failed for 1 posting(s)");
		assertThat(steps(first)).contains("CONTACTS null null null PARTIAL Contacts failed for 1 posting(s)")
			.anyMatch(step -> step.startsWith("CONTACTS " + failing + " SCORED SCORED FAILED Recording contacts failed:"));

		runFull();
		assertThat(stage(failing)).startsWith("SCORED", 2);

		UUID third = runFull();
		assertThat(stage(failing)).startsWith("NEEDS_ATTENTION", 3);
		assertThat(lastError(failing)).contains("contacts write failed");
		assertThat(steps(third)).anyMatch(
				step -> step.startsWith("CONTACTS " + failing + " SCORED NEEDS_ATTENTION FAILED Recording contacts"));

		UUID fourth = runFull();
		assertThat(steps(fourth)).as("NEEDS_ATTENTION is not retried by a Run")
			.filteredOn(step -> step.startsWith("CONTACTS"))
			.containsExactly(CONTACTS_DONE);
	}

	@Test
	void aContactsStepThatThrowsFailsTheRun() {
		UUID scored = posting("Java Developer", "Acme", "SCORED", "Mail careers@acme.in.");
		switchable.failWith(new IllegalStateException("database went away"));

		UUID run = runFull();

		assertThat(stage(scored)).containsExactly("SCORED", 0, null);
		assertThat(run(run)).containsEntry("status", "FAILED")
			.containsEntry("error", "Contacts failed: database went away");
		assertThat(steps(run)).contains("CONTACTS null null null FAILED Contacts failed: database went away");
	}

	@Test
	void recordingAContactClearsNotFound() {
		UUID found = posting("Java Developer", "Acme", "SCORED", "Mail careers@acme.in.");
		UUID none = posting("Java Developer", "Quietco", "SCORED", JAVA_DESCRIPTION);
		for (UUID posting : List.of(found, none)) {
			jdbc.update("insert into contacts_posting_state (posting_id, not_found_at, last_activity_at)"
					+ " values (?, now(), now())", posting);
		}

		runFull();

		assertThat(jdbc.queryForObject("select not_found_at from contacts_posting_state where posting_id = ?",
				Instant.class, found)).isNull();
		assertThat(jdbc.queryForObject("select not_found_at from contacts_posting_state where posting_id = ?",
				Instant.class, none)).as("nothing recorded: kept").isNotNull();
	}

	@Test
	void aContactTheUserDeletedStaysDeletedWhenRestoreRunsTheStepAgain() throws Exception {
		UUID posting = posting("Java Backend Developer", "Acme", "NEW",
				JAVA_DESCRIPTION + " Mail careers@acme.in or call +91 98470 12345.");
		published(posting, "infopark", "EMAIL", "hr@acme.in");
		runFull();
		assertThat(contacts(posting)).containsExactly("PUBLISHED infopark null hr@acme.in",
				"EXTRACTED null null careers@acme.in", "EXTRACTED null null +919847012345");
		for (String value : List.of("hr@acme.in", "careers@acme.in")) {
			UUID id = jdbc.queryForObject("select id from contacts_contact where posting_id = ? and email = ?",
					UUID.class, posting, value);
			assertThat(send("DELETE", "/api/contacts/" + id, null).statusCode()).isEqualTo(204);
		}
		assertThat(send("POST", "/api/postings/" + posting + "/dismiss", "{\"seen\": \"CONTACTS_READY\"}")
			.statusCode()).isEqualTo(204);

		HttpResponse<String> restored = send("POST", "/api/postings/" + posting + "/restore", "");
		assertThat(restored.statusCode()).isEqualTo(202);
		awaitFinished(UUID.fromString(JSON.readTree(restored.body()).get("id").asString()));

		assertThat(stage(posting)).containsExactly("CONTACTS_READY", 0, null);
		assertThat(contacts(posting)).as("the deleted ones are not recorded again")
			.containsExactly("EXTRACTED null null +919847012345");
	}

	@Test
	void aTargetedRunRecordsContactsOnlyForItsOwnScoredPostings() {
		UUID target = posting("Java Developer", "Targetco", "SCORED", "Mail careers@targetco.in.");
		UUID other = posting("Java Developer", "Otherco", "SCORED", "Mail careers@otherco.in.");
		UUID newOne = posting("Java Backend Developer", "Newco", "NEW", JAVA_DESCRIPTION + " Mail hr@newco.in.");

		UUID run = runs.startTargeted(List.of(target, newOne, UUID.randomUUID()), RunTrigger.MANUAL);
		awaitFinished(run);

		assertThat(stage(target)).containsExactly("CONTACTS_READY", 0, null);
		assertThat(stage(other)).containsExactly("SCORED", 0, null);
		assertThat(stage(newOne)).as("scored, then its contacts in the same Run").containsExactly("CONTACTS_READY", 0,
				null);
		assertThat(contacts(newOne)).containsExactly("EXTRACTED null null hr@newco.in");
		assertThat(run(run)).containsEntry("status", "SUCCESS");
		assertThat(steps(run)).containsExactlyInAnyOrder("SCORING " + newOne + " NEW SCORED SUCCESS null",
				"SCORING null null null SUCCESS engine KEYWORD",
				"CONTACTS " + target + " SCORED CONTACTS_READY SUCCESS null",
				"CONTACTS " + newOne + " SCORED CONTACTS_READY SUCCESS null", CONTACTS_DONE);
	}

	@Test
	void aPostingLockedByAnotherTransactionIsSkipped() throws Exception {
		UUID locked = posting("Java Developer", "Lockedco", "SCORED", "Mail careers@lockedco.in.");
		UUID run;
		try (Connection other = dataSource.getConnection()) {
			other.setAutoCommit(false);
			try (PreparedStatement lock = other.prepareStatement("select 1 from sourcing_posting where id = ? for update")) {
				lock.setObject(1, locked);
				lock.executeQuery().close();
				run = runs.startTargeted(List.of(locked), RunTrigger.MANUAL);
				awaitFinished(run);
			}
			finally {
				other.rollback();
			}
		}

		assertThat(stage(locked)).containsExactly("SCORED", 0, null);
		assertThat(steps(run)).filteredOn(step -> step.startsWith("CONTACTS")).containsExactly(CONTACTS_DONE);
	}

	@Test
	void theClaimReadsTheScoredPostingWithItsPublishedContactsAndNeedsATransaction() {
		UUID scored = posting("Java Developer", "Simelabs", "SCORED", "Some text.");
		published(scored, "infopark", "PHONE", "04844874290");
		published(scored, "infopark", "EMAIL", "hr@simelabs.com");
		UUID prelim = posting("Java Developer", "Prelimco", "PRELIM_SCORED", null);

		assertThat(claims.scoredPostingIds(10)).containsExactly(scored);
		assertThat(claims.scoredPostingIds(List.of(prelim, scored, UUID.randomUUID()))).containsExactly(scored);
		PostingForContacts claimed = new TransactionTemplate(transactionManager)
			.execute(status -> claims.claimScored(scored).orElseThrow());
		assertThat(claimed).isEqualTo(new PostingForContacts(scored, "Simelabs", "Some text.", 0,
				List.of(new PublishedPostingContact("infopark", ContactKind.EMAIL, "hr@simelabs.com"),
						new PublishedPostingContact("infopark", ContactKind.PHONE, "04844874290"))));
		Optional<PostingForContacts> notScored = new TransactionTemplate(transactionManager)
			.execute(status -> claims.claimScored(prelim));
		assertThat(notScored).isEmpty();
		assertThatThrownBy(() -> claims.claimScored(scored)).isInstanceOf(IllegalTransactionStateException.class);
	}

	@Test
	void aSuccessfulStepStartsTheNextStepWithItsOwnAttempts() {
		UUID scoredAfterFailures = posting("Java Developer", "Retryco", "NEW", JAVA_DESCRIPTION + " hr@retryco.in");
		jdbc.update("update sourcing_posting set attempts = 2, last_error = 'scoring broke' where id = ?",
				scoredAfterFailures);

		runFull();

		assertThat(stage(scoredAfterFailures)).as("scored, then contacts recorded; attempts start over at each step")
			.containsExactly("CONTACTS_READY", 0, null);
	}

	private HttpResponse<String> send(String method, String path, String body) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
			.header("Content-Type", "application/json");
		request.method(method,
				body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
		return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	/** Makes every insert of a contact with that email fail, as a broken contacts write. */
	private void failInsertsOf(String email) {
		jdbc.execute("""
				create or replace function contacts_contact_fail() returns trigger language plpgsql as $$
				begin
				    if new.email = '%s' then
				        raise exception 'contacts write failed';
				    end if;
				    return new;
				end $$""".formatted(email));
		jdbc.execute("create or replace trigger contacts_contact_fail before insert on contacts_contact"
				+ " for each row execute function contacts_contact_fail()");
	}

	private UUID posting(String title, String company, String stage, String description) {
		UUID id = UUID.randomUUID();
		inserted++;
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, normalized_company, normalized_title,
				    normalized_location, first_seen_at, stage, drop_reason)
				values (?, ?, ?, ?, ?, 'HYBRID', 'Kochi, Kerala', '{}', 'PUBLISHED', ?, lower(?), lower(?), 'kochi kerala',
				    ?, ?, ?)""", id, "https://example.com/" + id, "https://example.com/" + id, company, title,
				description, company, title, Timestamp.from(ContactsTestConfig.NOW.minusSeconds(3600 - inserted)), stage,
				stage.equals("DROPPED") ? "USER_DISMISSED" : null);
		return id;
	}

	private void published(UUID postingId, String source, String kind, String value) {
		jdbc.update("""
				insert into sourcing_posting_contact (id, posting_id, source_name, kind, value, first_seen_at)
				values (gen_random_uuid(), ?, ?, ?, ?, ?)""", postingId, source, kind, value,
				Timestamp.from(ContactsTestConfig.NOW.minusSeconds(3600)));
	}

	/** Each contact as "origin source name email-or-phone", in the order the detail page shows them. */
	private List<String> contacts(UUID postingId) {
		return jdbc.queryForList("""
				select origin || ' ' || coalesce(source_name, 'null') || ' ' || coalesce(name, 'null') || ' '
				    || coalesce(email, phone)
				from contacts_contact where posting_id = ?
				order by case origin when 'PUBLISHED' then 0 when 'EXTRACTED' then 1 else 2 end, created_at,
				    email nulls last, phone nulls last, id""", String.class, postingId);
	}

	private Instant lastActivity(UUID postingId) {
		return jdbc.queryForObject("select last_activity_at from contacts_posting_state where posting_id = ?",
				Instant.class, postingId);
	}

	private List<Object> stage(UUID id) {
		Map<String, Object> row = jdbc.queryForMap("select stage, attempts, last_error from sourcing_posting where id = ?",
				id);
		return Arrays.asList(row.get("stage"), row.get("attempts"), row.get("last_error"));
	}

	private String lastError(UUID id) {
		return jdbc.queryForObject("select last_error from sourcing_posting where id = ?", String.class, id);
	}

	private Map<String, Object> run(UUID id) {
		return jdbc.queryForMap("select status, error from pipeline_run where id = ?", id);
	}

	/** The Run's step rows, without the drafting step's (see {@link ContactsTestConfig.NoDrafts}). */
	private List<String> steps(UUID runId) {
		return jdbc.queryForList("select step || ' ' || coalesce(posting_id::text, 'null') || ' '"
				+ " || coalesce(stage_before, 'null') || ' ' || coalesce(stage_after, 'null') || ' ' || outcome || ' '"
				+ " || coalesce(error, 'null') from pipeline_run_step where run_id = ? and step <> 'DRAFTING'"
				+ " order by array_position(array['COLLECTION', 'SCORING', 'CONTACTS'], step), posting_id nulls last,"
				+ " started_at", String.class, runId);
	}

	private UUID runFull() {
		UUID id = runs.startFull(RunTrigger.MANUAL).orElseThrow();
		awaitFinished(id);
		return id;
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

	private int count(String sql, Object... args) {
		Integer count = jdbc.queryForObject(sql, Integer.class, args);
		return count == null ? 0 : count;
	}

}

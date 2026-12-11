package com.jobhunt.drafting;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.drafting.engine.DraftOutput;
import com.jobhunt.drafting.engine.DraftOutput.MatchPointOutput;
import com.jobhunt.pipeline.RunTrigger;
import com.jobhunt.pipeline.Runs;
import com.jobhunt.platform.SettableClock;
import com.jobhunt.platform.llm.FakeLlmPort;
import com.jobhunt.platform.llm.LlmException;
import com.jobhunt.platform.llm.LlmUse;
import com.jobhunt.sourcing.CollectionReport;
import com.jobhunt.sourcing.CollectionReport.SourceResult;
import com.jobhunt.sourcing.PostingCollector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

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
 * Email drafts and Open in Gmail (story 11) through real Runs and HTTP: real Postgres, the real contacts, drafting and
 * tracking services, a collector that collects nothing (each test inserts its own postings), and a
 * {@link FakeLlmPort} as Claude, with no key unless a test gives it one, so the free engine drafts by default. Every
 * row of the story's I/O matrix; {@code FreeEngineTest}, {@code LocationLinesTest}, {@code ClaudeEngineTest},
 * {@code DraftTemplateTest} and {@code ComposeUrlsTest} cover the rules.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, DraftingIT.FakesConfig.class })
class DraftingIT {

	/** 2026-11-05 08:30 IST. */
	static final Instant NOW = Instant.parse("2026-11-05T03:00:00Z");

	private static final Duration WAIT = Duration.ofSeconds(60);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final String DESCRIPTION = "We are hiring a backend engineer: Spring Boot, Kafka and REST APIs.";

	private static final String RESUME = "a".repeat(64);

	@Autowired
	private Runs runs;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private FakeLlmPort llm;

	@Autowired
	private Drafts drafts;

	@Autowired
	private DraftQueries draftQueries;

	@Autowired
	private SwitchableDrafts switchableDrafts;

	@Autowired
	private com.jobhunt.drafting.retention.DraftEditRetention retention;

	@Autowired
	private com.jobhunt.platform.llm.LlmProperties llmProperties;

	@Autowired
	private SettableClock clock;

	@LocalServerPort
	private int port;

	private final HttpClient client = HttpClient.newHttpClient();

	private int inserted;

	@BeforeEach
	void startEmpty() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, resumes_version,"
				+ " contacts_contact, contacts_posting_state, contacts_suppressed_value, scoring_score,"
				+ " sourcing_posting_contact, sourcing_posting_source, sourcing_posting");
		llm.reset();
		llm.configured(false);
		switchableDrafts.failWith(null);
		clock.set(NOW);
		inserted = 0;
	}

	@AfterEach
	void leaveNoRunActive() {
		await("every Run to finish", () -> count("select count(*) from pipeline_run where status = 'RUNNING'") == 0);
		jdbc.execute("drop trigger if exists drafting_draft_fail on drafting_draft");
		jdbc.execute("drop function if exists drafting_draft_fail()");
	}

	// --- Free draft, named contact, location lines -------------------------------------------------------------

	@Test
	void aFreeDraftIsMadeInTheRunAfterContactsAndShownOnThePostingPage() throws Exception {
		UUID posting = posting("Senior Backend Engineer - Java", "ThoughtMinds", "SCORED", "ONSITE", "Kochi, Kerala",
				DESCRIPTION);
		credit(posting, "himalayas");
		published(posting, "hr@thoughtminds.io");

		UUID run = runFull();

		assertThat(stage(posting)).containsExactly("DRAFTED", 0, null);
		assertThat(steps(run)).containsSubsequence("CONTACTS " + posting + " SCORED CONTACTS_READY SUCCESS null",
				"DRAFTING " + posting + " CONTACTS_READY DRAFTED SUCCESS null",
				"DRAFTING null null null SUCCESS engine FREE");
		assertThat(jdbc.queryForMap("select status, error, llm_calls from pipeline_run where id = ?", run))
			.containsEntry("status", "SUCCESS")
			.containsEntry("llm_calls", 0);
		Map<String, Object> draft = draftRow(posting);
		assertThat(draft.get("engine")).isEqualTo("FREE");
		assertThat(draft.get("edited_body")).isNull();
		assertThat(draft.get("generated_subject"))
			.isEqualTo("Senior Backend Engineer - Java at ThoughtMinds: Java/Spring Boot engineer, 3+ yrs, can join"
					+ " immediately");
		assertThat((String) draft.get("generated_body")).as("stored with the greeting unfilled")
			.startsWith("Hi {first_name},\n\n");
		String body = body(posting);
		assertThat(body).startsWith("Hi Hiring Team,\n\nI came across the Senior Backend Engineer - Java opening at"
				+ " ThoughtMinds (posted on Himalayas) and wanted to reach out to you directly.")
			.contains("- You're looking for Spring Boot: Java 8, 17 and 21 with Spring Boot",
					"- You're looking for REST: Designs and builds REST APIs and microservices.",
					"I'm based in Kochi, happy to work from the Kochi office, and can join immediately.")
			.endsWith("Thanks,\nAsha Menon")
			.doesNotContain("hr@thoughtminds.io", "{");
		assertThat(Arrays.asList((String[]) jdbc.queryForObject(
				"select fact_ids from drafting_draft where posting_id = ?", java.sql.Array.class, posting).getArray()))
			.containsExactly("java-spring", "rest-microservices");

		JsonNode detail = get("/api/inbox/postings/" + posting);
		assertThat(detail.get("posting").get("stage").asString()).isEqualTo("DRAFTED");
		assertThat(detail.get("draft").get("body").asString()).isEqualTo(body);
		assertThat(detail.get("draft").get("engine").asString()).isEqualTo("FREE");
		assertThat(detail.get("draft").get("edited").asBoolean()).isFalse();
	}

	@Test
	void aNamedContactIsGreetedByFirstNameAndEachWorkModeHasItsLine() {
		UUID anu = posting("Java Developer", "Acme", "CONTACTS_READY", "HYBRID", "Bengaluru, Karnataka", DESCRIPTION);
		userContact(anu, "Anu Mathew", "TA", "anu@acme.in");
		UUID remote = posting("Java Developer", "Remoteco", "CONTACTS_READY", "REMOTE", "Anywhere", DESCRIPTION);
		UUID pune = posting("Java Developer", "Puneco", "CONTACTS_READY", "ONSITE", "Pune, Maharashtra", DESCRIPTION);
		UUID unknown = posting("Java Developer", "Vagueco", "CONTACTS_READY", "UNKNOWN", "", DESCRIPTION);

		runFull();

		assertThat(body(anu)).startsWith("Hi Anu,\n").contains("Kochi, happy to work hybrid from Bangalore, and");
		assertThat(body(remote)).contains("Kochi, open to remote work, and").doesNotContain("(posted on");
		assertThat(body(pune)).contains("Kochi, open to relocating to Pune, and");
		assertThat(body(unknown)).contains("Kochi, open to remote, hybrid or on-site work, and");
	}

	@Test
	void onlyContactsReadyPostingsAreDrafted() {
		UUID prelim = posting("Java Developer", "Prelimco", "PRELIM_SCORED", "REMOTE", "", null);
		UUID applied = posting("Java Developer", "Appliedco", "APPLIED", "REMOTE", "", DESCRIPTION);

		UUID run = runFull();

		assertThat(stage(prelim)).containsExactly("PRELIM_SCORED", 0, null);
		assertThat(stage(applied)).containsExactly("APPLIED", 0, null);
		assertThat(count("select count(*) from drafting_draft")).isZero();
		assertThat(steps(run)).filteredOn(step -> step.startsWith("DRAFTING"))
			.containsExactly("DRAFTING null null null SUCCESS engine FREE");
	}

	@Test
	void aTargetedRunDraftsOnlyItsOwnPostings() {
		UUID mine = posting("Java Developer", "Mineco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);
		UUID other = posting("Java Developer", "Otherco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);

		UUID run = runs.startTargeted(List.of(mine), RunTrigger.MANUAL);
		awaitFinished(run);

		assertThat(stage(mine)).startsWith("DRAFTED");
		assertThat(stage(other)).startsWith("CONTACTS_READY");
	}

	// --- Checks -------------------------------------------------------------------------------------------------

	@Test
	void aDraftThatFailsItsChecksIsAFailedAttemptAndTheThirdNeedsAttention() {
		// A bridge sentence (an engine-supplied value, grounded: no number, no skill) mentions salary: the pay check
		// fails every attempt.
		llm.configured(true);
		llm.respondWith(LlmUse.DRAFTING, request -> output("messaging", "Salary is not a concern:", "java-spring",
				"Spring Boot:", "Hiring Team", "open to remote work"));
		UUID salary = posting("Java Developer", "Payco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);

		UUID first = runFull();

		assertThat(stage(salary)).containsExactly("CONTACTS_READY", 1,
				"The draft failed its checks: it mentions pay (Salary)");
		assertThat(count("select count(*) from drafting_draft")).isZero();
		assertThat(steps(first)).contains("DRAFTING " + salary
				+ " CONTACTS_READY CONTACTS_READY FAILED The draft failed its checks: it mentions pay (Salary)",
				"DRAFTING null null null PARTIAL engine CLAUDE; Drafting failed for 1 posting(s)");
		assertThat(jdbc.queryForMap("select status, error from pipeline_run where id = ?", first))
			.containsEntry("status", "PARTIAL")
			.containsEntry("error", "Drafting failed for 1 posting(s)");

		runFull();
		UUID third = runFull();

		assertThat(stage(salary)).startsWith("NEEDS_ATTENTION", 3);
		assertThat(steps(third)).contains("DRAFTING " + salary
				+ " CONTACTS_READY NEEDS_ATTENTION FAILED The draft failed its checks: it mentions pay (Salary)");
	}

	@Test
	void aPostingBackAtContactsReadyKeepsItsDraft() {
		UUID posting = posting("Java Developer", "Againco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);
		runFull();
		UUID draftId = draftId(posting);
		jdbc.update("update sourcing_posting set stage = 'CONTACTS_READY' where id = ?", posting);

		runFull();

		assertThat(stage(posting)).startsWith("DRAFTED");
		assertThat(draftId(posting)).isEqualTo(draftId);
		assertThat(count("select count(*) from drafting_draft")).isOne();
	}

	@Test
	void theGeneratedTextNeverChanges() {
		UUID posting = posting("Java Developer", "Fixedco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);
		runFull();

		org.assertj.core.api.Assertions
			.assertThatThrownBy(
					() -> jdbc.update("update drafting_draft set generated_body = 'x' where posting_id = ?", posting))
			.hasMessageContaining("drafting_draft generated fields are never changed");
	}

	// --- Claude engine --------------------------------------------------------------------------------------------

	@Test
	void withAKeyClaudeChoosesTheFactsAndItsTokensCountTowardTheRun() {
		llm.configured(true);
		UUID posting = posting("Java Developer", "Kafkaco", "CONTACTS_READY", "HYBRID", "Kochi", DESCRIPTION);
		userContact(posting, "Anu Mathew", null, "anu@kafkaco.in");
		llm.enqueue(LlmUse.DRAFTING, output("messaging", "You need Kafka-based messaging experience:", "java-spring",
				"You want Spring Boot services:", "Anu", "happy to work hybrid from Kochi"));

		UUID run = runFull();

		assertThat(stage(posting)).startsWith("DRAFTED");
		assertThat(draftRow(posting).get("engine")).isEqualTo("CLAUDE");
		assertThat(body(posting)).startsWith("Hi Anu,")
			.contains("- You need Kafka-based messaging experience: Apache Kafka and MQTT messaging.\n",
					"- You want Spring Boot services: Java 8, 17 and 21", "Kochi, happy to work hybrid from Kochi, and");
		assertThat(jdbc.queryForMap("select status, llm_calls, llm_input_tokens from pipeline_run where id = ?", run))
			.containsEntry("status", "SUCCESS")
			.containsEntry("llm_calls", 1)
			.containsEntry("llm_input_tokens", FakeLlmPort.INPUT_TOKENS);
		assertThat(steps(run)).contains("DRAFTING null null null SUCCESS engine CLAUDE");
		assertThat(llm.requests().getFirst().system() + llm.requests().getFirst().prompt()).as("no contact email")
			.doesNotContain("anu@kafkaco.in");
	}

	@Test
	void anUngroundedClaudeAnswerIsRejectedAsAFailedAttempt() {
		llm.configured(true);
		UUID unknownFact = posting("Java Developer", "Kubeco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);
		UUID years = posting("Java Developer", "Yearsco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);
		llm.enqueue(LlmUse.DRAFTING, output("kubernetes", "You need Kubernetes:", "messaging", "Kafka:", "Hiring Team",
				"open to remote work"));
		llm.enqueue(LlmUse.DRAFTING, output("java-spring", "You want 5 years of Java:", "messaging", "Kafka:",
				"Hiring Team", "open to remote work"));

		UUID run = runFull();

		assertThat(stage(unknownFact)).containsExactly("CONTACTS_READY", 1,
				"Claude's draft was rejected: it cites the unknown fact id \"kubernetes\"");
		assertThat(stage(years)).startsWith("CONTACTS_READY", 1);
		assertThat(lastError(years)).contains("has the number 5");
		assertThat(count("select count(*) from drafting_draft")).isZero();
		assertThat(jdbc.queryForMap("select status, llm_calls, llm_output_tokens from pipeline_run where id = ?", run))
			.containsEntry("status", "PARTIAL")
			.containsEntry("llm_calls", 2)
			.containsEntry("llm_output_tokens", 2 * FakeLlmPort.OUTPUT_TOKENS);
	}

	@Test
	void aClaudeFailureOrRefusalIsAFailedAttempt() {
		llm.configured(true);
		UUID posting = posting("Java Developer", "Refusedco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);
		llm.enqueueFailure(LlmUse.DRAFTING, new LlmException("Claude refused the request", 40, 2, null));

		runFull();

		assertThat(stage(posting)).containsExactly("CONTACTS_READY", 1, "Claude refused the request");
	}

	@Test
	void pastTheRunsCallCapPostingsStayContactsReadyWithNoAttempt() {
		llm.configured(true);
		UUID posting = posting("Java Developer", "Cappedco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);
		List<DraftingAttempt> attempts = new java.util.ArrayList<>();

		// As the pipeline calls it when the Run's scoring step has already made all 300 calls of the cap.
		DraftingReport report = drafts.draftAllReady(300, attempts::add);

		assertThat(report.leftByCap()).isOne();
		assertThat(report.complete()).isFalse();
		assertThat(report.problems()).containsExactly("LLM call cap of 300 reached; 1 posting(s) left CONTACTS_READY");
		assertThat(attempts).isEmpty();
		assertThat(llm.requests()).isEmpty();
		assertThat(stage(posting)).containsExactly("CONTACTS_READY", 0, null);

		llm.enqueue(LlmUse.DRAFTING, output("messaging", "Kafka:", "java-spring", "Spring Boot:", "Hiring Team",
				"open to remote work"));
		DraftingReport fresh = drafts.draftAllReady(299, attempts::add);
		assertThat(fresh.llmCalls()).isOne();
		assertThat(stage(posting)).startsWith("DRAFTED");
	}

	@Test
	void withAKeyThatTurnsOutMissingPostingsStayContactsReady() {
		UUID posting = posting("Java Developer", "Keylessco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);
		llm.configured(true);
		llm.respondWith(LlmUse.DRAFTING, request -> new com.jobhunt.platform.llm.LlmNotConfiguredException());

		DraftingReport report = drafts.draftAllReady(0, attempt -> {
		});

		assertThat(report.skippedNoKey()).isOne();
		assertThat(report.problems()).containsExactly("ANTHROPIC_API_KEY is not set");
		assertThat(stage(posting)).containsExactly("CONTACTS_READY", 0, null);
	}

	// --- Edit, Open in Gmail, Undo --------------------------------------------------------------------------------

	@Test
	void theUserEditsAndResetsTheDraftAndComposeUsesTheEditedText() throws Exception {
		UUID posting = drafted("hr@x.com");
		UUID draftId = draftId(posting);
		String generated = body(posting);

		HttpResponse<String> saved = send("PUT", "/api/drafting/drafts/" + draftId,
				"{\"subject\": \"My subject\", \"body\": \"Hi,\\nmy own words, can join immediately.\"}");

		assertThat(saved.statusCode()).isEqualTo(200);
		assertThat(JSON.readTree(saved.body()).get("edited").asBoolean()).isTrue();
		assertThat(draftRow(posting)).containsEntry("edited_subject", "My subject")
			.containsEntry("edited_body", "Hi,\nmy own words, can join immediately.")
			.containsEntry("generated_body", storedBody(posting));
		JsonNode applied = fromDraft(draftId, RESUME, 200);
		assertThat(applied.get("subject").asString()).isEqualTo("My subject");
		assertThat(query(applied.get("composeUrl").asString())).containsEntry("body",
				"Hi,\nmy own words, can join immediately.");

		assertThat(send("DELETE", "/api/drafting/drafts/" + draftId + "/edits", null).statusCode())
			.as("sent: locked until undone").isEqualTo(409);
		send("POST", "/api/tracking/applications/" + applied.get("application").get("id").asString() + "/undo-applied",
				null);

		HttpResponse<String> reset = send("DELETE", "/api/drafting/drafts/" + draftId + "/edits", null);
		assertThat(reset.statusCode()).isEqualTo(200);
		assertThat(JSON.readTree(reset.body()).get("body").asString()).isEqualTo(generated);
		assertThat(draftRow(posting).get("edited_body")).isNull();

		assertThat(send("PUT", "/api/drafting/drafts/" + draftId, "{\"subject\": \" \", \"body\": \"x\"}").statusCode())
			.isEqualTo(400);
		assertThat(send("PUT", "/api/drafting/drafts/" + UUID.randomUUID(), "{\"subject\": \"s\", \"body\": \"b\"}")
			.statusCode()).isEqualTo(404);
	}

	@Test
	void openInGmailRecordsTheApplicationAndReturnsTheComposeUrl() throws Exception {
		UUID posting = drafted("hr@x.com");
		UUID draftId = draftId(posting);

		JsonNode applied = fromDraft(draftId, RESUME, 200);

		assertThat(applied.get("created").asBoolean()).isTrue();
		assertThat(applied.get("copyBody").asBoolean()).isFalse();
		assertThat(applied.get("to").asString()).isEqualTo("hr@x.com");
		Map<String, String> query = query(applied.get("composeUrl").asString());
		assertThat(applied.get("composeUrl").asString()).startsWith("https://mail.google.com/mail/?view=cm&fs=1&to=");
		assertThat(query).containsEntry("to", "hr@x.com")
			.containsEntry("su", (String) draftRow(posting).get("generated_subject"))
			.containsEntry("body", body(posting));
		JsonNode application = applied.get("application");
		assertThat(application.get("status").asString()).isEqualTo("APPLIED");
		assertThat(application.get("channel").asString()).isEqualTo("EMAIL");
		assertThat(application.get("resumeHash").asString()).isEqualTo(RESUME);
		assertThat(application.get("contactEmail").asString()).isEqualTo("hr@x.com");
		assertThat(application.get("draftId").asString()).isEqualTo(draftId.toString());
		assertThat(application.get("undoable").asBoolean()).isTrue();
		assertThat(application.get("appliedAt").asString()).isEqualTo("2026-11-05");
		assertThat(stage(posting)).startsWith("APPLIED");

		JsonNode detail = get("/api/inbox/postings/" + posting);
		assertThat(detail.get("application").get("fromDraft").asBoolean()).isTrue();
		assertThat(detail.get("application").get("status").asString()).isEqualTo("APPLIED");
	}

	@Test
	void aSecondClickReturnsTheSameApplicationAndUrlAndWritesNothing() throws Exception {
		UUID posting = drafted("hr@x.com");
		UUID draftId = draftId(posting);
		JsonNode first = fromDraft(draftId, RESUME, 200);

		JsonNode second = fromDraft(draftId, RESUME, 200);

		assertThat(second.get("created").asBoolean()).isFalse();
		assertThat(second.get("application").get("id")).isEqualTo(first.get("application").get("id"));
		assertThat(second.get("composeUrl")).isEqualTo(first.get("composeUrl"));
		assertThat(count("select count(*) from tracking_application")).isOne();
		assertThat(count("select count(*) from tracking_status_history")).isOne();
	}

	@Test
	void withOnlyAPhoneContactOpenInGmailIs409() throws Exception {
		UUID posting = posting("Java Developer", "Phoneco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);
		jdbc.update("""
				insert into contacts_contact (id, posting_id, origin, phone, created_at, updated_at)
				values (gen_random_uuid(), ?, 'USER', '+919847012345', now(), now())""", posting);
		runFull();
		insertResume();

		HttpResponse<String> response = send("POST", "/api/tracking/applications/from-draft",
				"{\"draftId\": \"" + draftId(posting) + "\", \"resumeHash\": \"" + RESUME + "\"}");

		assertThat(response.statusCode()).isEqualTo(409);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).contains("problem+json"));
		assertThat(JSON.readTree(response.body()).get("detail").asString()).contains("no contact email");
		assertThat(count("select count(*) from tracking_application")).isZero();
		assertThat(stage(posting)).startsWith("DRAFTED");
	}

	@Test
	void aResumeVersionIsRequiredAndMustExist() throws Exception {
		UUID draftId = draftId(drafted("hr@x.com"));

		assertThat(send("POST", "/api/tracking/applications/from-draft", "{\"draftId\": \"" + draftId + "\"}")
			.statusCode()).isEqualTo(400);
		assertThat(send("POST", "/api/tracking/applications/from-draft",
				"{\"draftId\": \"" + draftId + "\", \"resumeHash\": \"" + "b".repeat(64) + "\"}").statusCode())
			.isEqualTo(400);
		assertThat(send("POST", "/api/tracking/applications/from-draft",
				"{\"draftId\": \"" + UUID.randomUUID() + "\", \"resumeHash\": \"" + RESUME + "\"}").statusCode())
			.isEqualTo(404);
		assertThat(count("select count(*) from tracking_application")).isZero();
	}

	@Test
	void aLongBodyIsLeftOutOfTheUrlForTheUserToPaste() throws Exception {
		UUID posting = drafted("hr@x.com");
		UUID draftId = draftId(posting);
		String longBody = "Hi,\n" + "word ".repeat(400) + "can join immediately.";
		assertThat(send("PUT", "/api/drafting/drafts/" + draftId,
				JSON.writeValueAsString(Map.of("subject", "S", "body", longBody))).statusCode()).isEqualTo(200);

		JsonNode applied = fromDraft(draftId, RESUME, 200);

		assertThat(applied.get("copyBody").asBoolean()).isTrue();
		assertThat(applied.get("composeUrl").asString()).doesNotContain("body=");
		assertThat(applied.get("body").asString()).isEqualTo(longBody);
	}

	@Test
	void composeWritesToTheContactEmailAsItIsNow() throws Exception {
		UUID posting = drafted("old@x.com");
		jdbc.update("update contacts_contact set email = 'new@x.com' where posting_id = ?", posting);

		JsonNode applied = fromDraft(draftId(posting), RESUME, 200);

		assertThat(applied.get("to").asString()).isEqualTo("new@x.com");
		assertThat(query(applied.get("composeUrl").asString())).containsEntry("to", "new@x.com");
		assertThat(applied.get("application").get("contactEmail").asString()).isEqualTo("new@x.com");
	}

	@Test
	void undoAppliedAppendsWithdrawnAndTheDraftCanBeSentAgain() throws Exception {
		UUID posting = drafted("hr@x.com");
		UUID draftId = draftId(posting);
		String first = fromDraft(draftId, RESUME, 200).get("application").get("id").asString();

		HttpResponse<String> undone = send("POST", "/api/tracking/applications/" + first + "/undo-applied", null);

		assertThat(undone.statusCode()).isEqualTo(200);
		JsonNode detail = JSON.readTree(undone.body());
		assertThat(detail.get("status").asString()).isEqualTo("WITHDRAWN");
		assertThat(detail.get("undoable").asBoolean()).isFalse();
		assertThat(detail.get("history").get(0).get("note").asString()).isEqualTo("Undo applied");
		assertThat(detail.get("history").get(1).get("status").asString()).isEqualTo("APPLIED");
		assertThat(stage(posting)).startsWith("APPLIED");
		assertThat(send("POST", "/api/tracking/applications/" + first + "/undo-applied", null).statusCode())
			.as("no longer Applied").isEqualTo(409);

		JsonNode again = fromDraft(draftId, RESUME, 200);

		assertThat(again.get("created").asBoolean()).isTrue();
		assertThat(again.get("application").get("id").asString()).isNotEqualTo(first);
		assertThat(count("select count(*) from tracking_application where draft_id = ?", draftId)).isEqualTo(2);
	}

	@Test
	void onlyAnApplicationSentFromADraftCanBeUndone() throws Exception {
		UUID posting = posting("Java Developer", "Markedco", "SCORED", "REMOTE", "", DESCRIPTION);
		HttpResponse<String> marked = send("POST", "/api/tracking/postings/" + posting + "/applications", null);
		String id = JSON.readTree(marked.body()).get("id").asString();

		assertThat(send("POST", "/api/tracking/applications/" + id + "/undo-applied", null).statusCode())
			.isEqualTo(409);
		assertThat(send("POST", "/api/tracking/applications/" + UUID.randomUUID() + "/undo-applied", null)
			.statusCode()).isEqualTo(404);
	}

	// --- Review fixes: greeting at read time, checks, step failures, edits, from-draft -------------------------------

	@Test
	void theStoredBodyHoldsNoNameAndTheGreetingFollowsTheCurrentContact() throws Exception {
		UUID posting = posting("Java Developer", "Greetco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);
		userContact(posting, "Anu Mathew", "TA", "anu@greetco.in");
		runFull();
		insertResume();

		assertThat(storedBody(posting)).startsWith("Hi {first_name},").doesNotContain("Anu");
		assertThat(get("/api/inbox/postings/" + posting).get("draft").get("body").asString()).startsWith("Hi Anu,");

		jdbc.update("update contacts_contact set name = 'Dr. Priya Nair' where posting_id = ?", posting);

		assertThat(get("/api/inbox/postings/" + posting).get("draft").get("body").asString()).startsWith("Hi Priya,");
		JsonNode applied = fromDraft(draftId(posting), RESUME, 200);
		assertThat(applied.get("body").asString()).startsWith("Hi Priya,");
		assertThat(query(applied.get("composeUrl").asString()).get("body")).startsWith("Hi Priya,");
	}

	@Test
	void whatThePostingSaysOfItselfIsNotChecked() {
		UUID braces = posting("Java Developer {Remote}", "Braceco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);
		UUID lpa = posting("Java Developer", "LPA Labs", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);

		runFull();

		assertThat(stage(braces)).containsExactly("DRAFTED", 0, null);
		assertThat(stage(lpa)).containsExactly("DRAFTED", 0, null);
		assertThat((String) draftRow(braces).get("generated_subject")).startsWith("Java Developer {Remote} at Braceco");
		assertThat(body(lpa)).contains("opening at LPA Labs");
	}

	@Test
	void aDraftingStepThatThrowsFailsTheRun() {
		posting("Java Developer", "Throwco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);
		switchableDrafts.failWith(new IllegalStateException("drafting went away"));

		UUID run = runFull();

		assertThat(jdbc.queryForMap("select status, error from pipeline_run where id = ?", run))
			.containsEntry("status", "FAILED")
			.containsEntry("error", "Drafting failed: drafting went away");
		assertThat(steps(run)).filteredOn(step -> step.startsWith("DRAFTING"))
			.containsExactly("DRAFTING null null null FAILED Drafting failed: drafting went away");
	}

	@Test
	void aFailedDraftWriteIsAFailedAttemptAndItsClaudeTokensStillCount() {
		llm.configured(true);
		UUID posting = posting("Java Developer", "Writefailco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);
		llm.enqueue(LlmUse.DRAFTING, output("messaging", "Kafka:", "java-spring", "Spring Boot:", "Hiring Team",
				"open to remote work"));
		jdbc.execute("""
				create or replace function drafting_draft_fail() returns trigger language plpgsql as $$
				begin
				    if new.posting_id = '%s' then
				        raise exception 'draft write failed';
				    end if;
				    return new;
				end $$""".formatted(posting));
		jdbc.execute("create or replace trigger drafting_draft_fail before insert on drafting_draft"
				+ " for each row execute function drafting_draft_fail()");

		UUID run = runFull();

		assertThat(stage(posting)).startsWith("CONTACTS_READY", 1);
		assertThat(lastError(posting)).startsWith("Storing the draft failed: ").contains("draft write failed");
		assertThat(count("select count(*) from drafting_draft")).isZero();
		assertThat(jdbc.queryForMap("select status, llm_calls, llm_input_tokens from pipeline_run where id = ?", run))
			.containsEntry("status", "PARTIAL")
			.containsEntry("llm_calls", 1)
			.containsEntry("llm_input_tokens", FakeLlmPort.INPUT_TOKENS);
	}

	@Test
	void onlyDraftingOptsIntoRefusalFallbacks() {
		assertThat(llmProperties.use(LlmUse.DRAFTING).refusalFallback()).isTrue();
		assertThat(llmProperties.use(LlmUse.SCORING).refusalFallback()).isFalse();
		assertThat(llmProperties.use(LlmUse.EXTRACTION).refusalFallback()).isFalse();
	}

	@Test
	void savingTheGeneratedTextIsNoEdit() throws Exception {
		UUID posting = drafted("hr@x.com");
		UUID draftId = draftId(posting);
		String subject = (String) draftRow(posting).get("generated_subject");

		HttpResponse<String> saved = send("PUT", "/api/drafting/drafts/" + draftId,
				JSON.writeValueAsString(Map.of("subject", subject, "body", body(posting))));

		assertThat(saved.statusCode()).isEqualTo(200);
		assertThat(JSON.readTree(saved.body()).get("edited").asBoolean()).isFalse();
		assertThat(draftRow(posting)).containsEntry("edited_subject", null).containsEntry("edited_body", null);
	}

	@Test
	void anEditOverTheLimitsOrASubjectOfMoreThanOneLineIs400() throws Exception {
		UUID draftId = draftId(drafted("hr@x.com"));

		for (String subject : new String[] { "s".repeat(301), "two\nlines", "two\rlines", "two\u2028lines",
				"two\u2029lines" }) {
			HttpResponse<String> response = send("PUT", "/api/drafting/drafts/" + draftId,
					JSON.writeValueAsString(Map.of("subject", subject, "body", "can join immediately")));
			assertThat(response.statusCode()).as(subject).isEqualTo(400);
		}
		HttpResponse<String> longBody = send("PUT", "/api/drafting/drafts/" + draftId,
				JSON.writeValueAsString(Map.of("subject", "S", "body", "b".repeat(20_001))));
		assertThat(longBody.statusCode()).isEqualTo(400);
		assertThat(JSON.readTree(longBody.body()).get("detail").asString()).contains("20000");
		assertThat(count("select count(*) from drafting_draft where edited_at is not null")).isZero();
	}

	@Test
	void aSentDraftCannotBeEditedUntilAppliedIsUndone() throws Exception {
		UUID posting = drafted("hr@x.com");
		UUID draftId = draftId(posting);
		String application = fromDraft(draftId, RESUME, 200).get("application").get("id").asString();
		assertThat(get("/api/inbox/postings/" + posting).get("draft").get("sent").asBoolean()).isTrue();

		HttpResponse<String> edit = send("PUT", "/api/drafting/drafts/" + draftId,
				"{\"subject\": \"S\", \"body\": \"can join immediately\"}");
		HttpResponse<String> reset = send("DELETE", "/api/drafting/drafts/" + draftId + "/edits", null);

		assertThat(edit.statusCode()).isEqualTo(409);
		assertThat(JSON.readTree(edit.body()).get("detail").asString())
			.isEqualTo("Sent drafts can't be edited; undo applied first.");
		assertThat(reset.statusCode()).isEqualTo(409);

		send("POST", "/api/tracking/applications/" + application + "/undo-applied", null);

		assertThat(get("/api/inbox/postings/" + posting).get("draft").get("sent").asBoolean()).isFalse();
		assertThat(send("PUT", "/api/drafting/drafts/" + draftId,
				"{\"subject\": \"S\", \"body\": \"can join immediately\"}").statusCode()).isEqualTo(200);
	}

	@Test
	void editsAreClearedOnceThePostingsContactDetailsWerePurged() throws Exception {
		UUID purged = drafted("hr@x.com");
		UUID kept = posting("Java Developer", "Keptco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);
		runFull();
		clock.set(NOW.minusSeconds(7200));
		for (UUID posting : List.of(purged, kept)) {
			assertThat(send("PUT", "/api/drafting/drafts/" + draftId(posting),
					"{\"subject\": \"S\", \"body\": \"Dear Anu, can join immediately\"}").statusCode()).isEqualTo(200);
		}
		clock.set(NOW);
		jdbc.update("insert into contacts_posting_state (posting_id, last_activity_at, purged_at) values (?, ?, ?)",
				purged, Timestamp.from(NOW.minusSeconds(90L * 86_400)), Timestamp.from(NOW.minusSeconds(3600)));

		int cleared = retention.purge();

		assertThat(cleared).isOne();
		assertThat(draftRow(purged)).containsEntry("edited_subject", null).containsEntry("edited_body", null);
		assertThat(draftRow(kept)).containsEntry("edited_body", "Dear Anu, can join immediately");
		assertThat(storedBody(purged)).as("the generated text is untouched").startsWith("Hi {first_name},");

		// An edit saved after the purge is kept.
		send("PUT", "/api/drafting/drafts/" + draftId(purged), "{\"subject\": \"S2\", \"body\": \"can join immediately\"}");
		assertThat(retention.purge()).isZero();
		assertThat(draftRow(purged)).containsEntry("edited_subject", "S2");
	}

	@Test
	void openInGmailOnAPostingMarkedAppliedIs409WithNoSecondApplication() throws Exception {
		UUID posting = drafted("hr@x.com");
		assertThat(send("POST", "/api/tracking/postings/" + posting + "/applications", null).statusCode())
			.isEqualTo(201);

		HttpResponse<String> response = send("POST", "/api/tracking/applications/from-draft",
				"{\"draftId\": \"" + draftId(posting) + "\", \"resumeHash\": \"" + RESUME + "\"}");

		assertThat(response.statusCode()).isEqualTo(409);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).contains("problem+json"));
		assertThat(JSON.readTree(response.body()).get("detail").asString()).contains("already has an open application");
		assertThat(count("select count(*) from tracking_application")).isOne();
	}

	@Test
	void twoClicksAtOnceRecordOneApplicationAndBothGetIt() throws Exception {
		UUID posting = drafted("hr@x.com");
		String body = "{\"draftId\": \"" + draftId(posting) + "\", \"resumeHash\": \"" + RESUME + "\"}";
		HttpRequest request = HttpRequest.newBuilder(
				URI.create("http://localhost:" + port + "/api/tracking/applications/from-draft"))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body))
			.build();

		var first = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
		var second = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
		HttpResponse<String> a = first.get();
		HttpResponse<String> b = second.get();

		assertThat(a.statusCode()).as(a.body()).isEqualTo(200);
		assertThat(b.statusCode()).as(b.body()).isEqualTo(200);
		assertThat(JSON.readTree(a.body()).get("application").get("id"))
			.isEqualTo(JSON.readTree(b.body()).get("application").get("id"));
		assertThat(count("select count(*) from tracking_application")).isOne();
		assertThat(count("select count(*) from tracking_status_history")).isOne();
	}

	@Test
	void aSecondClickAfterTheContactEmailWentReturnsTheSameApplicationWithNoRecipient() throws Exception {
		UUID posting = drafted("hr@x.com");
		UUID draftId = draftId(posting);
		JsonNode first = fromDraft(draftId, RESUME, 200);
		jdbc.update("update contacts_contact set email = null, name = 'Anu' where posting_id = ?", posting);

		JsonNode second = fromDraft(draftId, RESUME, 200);

		assertThat(second.get("created").asBoolean()).isFalse();
		assertThat(second.get("application").get("id")).isEqualTo(first.get("application").get("id"));
		assertThat(second.get("noContactEmail").asBoolean()).isTrue();
		assertThat(second.get("to").isNull()).isTrue();
		assertThat(second.get("composeUrl").asString()).startsWith("https://mail.google.com/mail/?view=cm&fs=1&su=")
			.doesNotContain("to=");
		assertThat(second.get("application").get("resume").get("label").asString()).isEqualTo("Backend v1");
		assertThat(count("select count(*) from tracking_application")).isOne();
	}

	// --- helpers --------------------------------------------------------------------------------------------------

	/** A drafted posting whose contact has {@code email}, and a stored resume version. */
	private UUID drafted(String email) {
		UUID posting = posting("Java Developer", "Draftco", "CONTACTS_READY", "REMOTE", "", DESCRIPTION);
		userContact(posting, null, null, email);
		runFull();
		assertThat(stage(posting)).startsWith("DRAFTED");
		insertResume();
		return posting;
	}

	private JsonNode fromDraft(UUID draftId, String resumeHash, int status) throws Exception {
		HttpResponse<String> response = send("POST", "/api/tracking/applications/from-draft",
				"{\"draftId\": \"" + draftId + "\", \"resumeHash\": \"" + resumeHash + "\"}");
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		return JSON.readTree(response.body());
	}

	private void insertResume() {
		if (count("select count(*) from resumes_version where hash = ?", RESUME) == 0) {
			jdbc.update("insert into resumes_version (hash, label, original_name, size_bytes, uploaded_at)"
					+ " values (?, 'Backend v1', 'resume.pdf', 1000, ?)", RESUME, Timestamp.from(NOW));
		}
	}

	private static DraftOutput output(String fact1, String bridge1, String fact2, String bridge2, String firstName,
			String line) {
		return new DraftOutput(List.of(new MatchPointOutput(fact1, "req", bridge1),
				new MatchPointOutput(fact2, "req", bridge2)), firstName, line);
	}

	private static Map<String, String> query(String url) {
		return Arrays.stream(URI.create(url).getRawQuery().split("&"))
			.map(pair -> pair.split("=", 2))
			.collect(Collectors.toMap(pair -> pair[0], pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
	}

	private JsonNode get(String path) throws Exception {
		HttpResponse<String> response = send("GET", path, null);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private HttpResponse<String> send(String method, String path, String body) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
			.header("Content-Type", "application/json");
		request.method(method,
				body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
		return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	private UUID posting(String title, String company, String stage, String workMode, String location,
			String description) {
		UUID id = UUID.randomUUID();
		inserted++;
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, normalized_company, normalized_title,
				    normalized_location, first_seen_at, stage)
				values (?, ?, ?, ?, ?, ?, ?, '{}', 'PUBLISHED', ?, lower(?), lower(?), lower(?), ?, ?)""", id,
				"https://example.com/" + id, "https://example.com/" + id, company, title, workMode, location,
				description, company, title, location, Timestamp.from(NOW.minusSeconds(3600 - inserted)), stage);
		return id;
	}

	private void credit(UUID postingId, String source) {
		jdbc.update("""
				insert into sourcing_posting_source (id, posting_id, source_name, source_url, external_id, posted_at,
				    first_seen_at)
				values (gen_random_uuid(), ?, ?, ?, ?, null, ?)""", postingId, source, "https://example.com/s/" + postingId,
				postingId.toString(), Timestamp.from(NOW.minusSeconds(3600)));
	}

	private void published(UUID postingId, String email) {
		jdbc.update("""
				insert into sourcing_posting_contact (id, posting_id, source_name, kind, value, first_seen_at)
				values (gen_random_uuid(), ?, 'infopark', 'EMAIL', ?, ?)""", postingId, email,
				Timestamp.from(NOW.minusSeconds(3600)));
	}

	private void userContact(UUID postingId, String name, String role, String email) {
		jdbc.update("""
				insert into contacts_contact (id, posting_id, origin, name, role, email, created_at, updated_at)
				values (gen_random_uuid(), ?, 'USER', ?, ?, ?, now(), now())""", postingId, name, role, email);
	}

	private Map<String, Object> draftRow(UUID postingId) {
		return jdbc.queryForMap("select * from drafting_draft where posting_id = ?", postingId);
	}

	private UUID draftId(UUID postingId) {
		return jdbc.queryForObject("select id from drafting_draft where posting_id = ?", UUID.class, postingId);
	}

	/** The generated body as stored: {@code {first_name}} unfilled. */
	private String storedBody(UUID postingId) {
		return jdbc.queryForObject("select generated_body from drafting_draft where posting_id = ?", String.class,
				postingId);
	}

	/** The generated body as read: the greeting filled from the current contact. */
	private String body(UUID postingId) {
		return draftQueries.forPosting(postingId).orElseThrow().generatedBody();
	}

	private List<Object> stage(UUID id) {
		Map<String, Object> row = jdbc.queryForMap("select stage, attempts, last_error from sourcing_posting where id = ?",
				id);
		return Arrays.asList(row.get("stage"), row.get("attempts"), row.get("last_error"));
	}

	private String lastError(UUID id) {
		return jdbc.queryForObject("select last_error from sourcing_posting where id = ?", String.class, id);
	}

	private List<String> steps(UUID runId) {
		return jdbc.queryForList("select step || ' ' || coalesce(posting_id::text, 'null') || ' '"
				+ " || coalesce(stage_before, 'null') || ' ' || coalesce(stage_after, 'null') || ' ' || outcome || ' '"
				+ " || coalesce(error, 'null') from pipeline_run_step where run_id = ?"
				+ " order by array_position(array['COLLECTION', 'SCORING', 'CONTACTS', 'DRAFTING'], step),"
				+ " posting_id nulls last, started_at", String.class, runId);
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

	@TestConfiguration(proxyBeanMethods = false)
	static class FakesConfig {

		@Bean
		@Primary
		SettableClock settableClock() {
			return new SettableClock(NOW);
		}

		@Bean
		@Primary
		FakeLlmPort fakeLlmPort() {
			return new FakeLlmPort();
		}

		@Bean
		@Primary
		PostingCollector emptyCollector() {
			return runStart -> new CollectionReport(runStart,
					List.of(new SourceResult("jobicy", 0, 0, 0, 0, 0, 0, false, null)));
		}

		@Bean
		@Primary
		SwitchableDrafts switchableDrafts(@Qualifier("draftingService") Drafts real) {
			return new SwitchableDrafts(real);
		}

	}

	/** The real drafting step, unless set to throw. */
	static final class SwitchableDrafts implements Drafts {

		private final Drafts real;

		private volatile RuntimeException failure;

		SwitchableDrafts(Drafts real) {
			this.real = real;
		}

		void failWith(RuntimeException failure) {
			this.failure = failure;
		}

		@Override
		public DraftingReport draftAllReady(int llmCallsUsed, java.util.function.Consumer<DraftingAttempt> onAttempt) {
			throwIfSet();
			return real.draftAllReady(llmCallsUsed, onAttempt);
		}

		@Override
		public DraftingReport draftReady(java.util.Collection<UUID> postingIds, int llmCallsUsed,
				java.util.function.Consumer<DraftingAttempt> onAttempt) {
			throwIfSet();
			return real.draftReady(postingIds, llmCallsUsed, onAttempt);
		}

		private void throwIfSet() {
			RuntimeException toThrow = failure;
			if (toThrow != null) {
				throw toThrow;
			}
		}

	}

}

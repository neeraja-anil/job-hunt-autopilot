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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.contacts.retention.ContactRetention;
import com.jobhunt.drafting.engine.DraftOutput.MatchPointOutput;
import com.jobhunt.drafting.engine.ReferralOutput;
import com.jobhunt.drafting.retention.DraftEditRetention;
import com.jobhunt.platform.SettableClock;
import com.jobhunt.platform.llm.FakeLlmPort;
import com.jobhunt.platform.llm.LlmException;
import com.jobhunt.platform.llm.LlmUse;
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
 * Referral candidates and their drafts (story 14) over HTTP against real Postgres: the referral searches, candidate
 * add, edit, state and delete, the note and message (free engine by default, Claude's bridge with a key), edits and
 * reset, the tracker's referral filter and badge, and 90-day retention. One test per row of the story's I/O matrix,
 * and more; {@code ReferralNotesTest} and {@code ReferralTemplatesTest} cover the fitting and the templates. Shares
 * {@link DraftingIT}'s context: a {@link FakeLlmPort} with no key unless a test gives it one.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, DraftingIT.FakesConfig.class })
class ReferralsIT {

	private static final Instant NOW = DraftingIT.NOW;

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final String DESCRIPTION = "We are hiring a backend engineer: Spring Boot, Kafka and REST APIs.";

	private static final String RAHUL = """
			{"name": "Rahul Menon", "role": "Senior Engineer", "profileUrl": "https://www.linkedin.com/in/rahul"}""";

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private FakeLlmPort llm;

	@Autowired
	private SettableClock clock;

	@Autowired
	private ContactRetention contactRetention;

	@Autowired
	private DraftEditRetention draftRetention;

	@LocalServerPort
	private int port;

	private final HttpClient client = HttpClient.newHttpClient();

	@BeforeEach
	void startEmpty() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, resumes_version, contacts_contact, contacts_posting_state,"
				+ " contacts_suppressed_value, scoring_score, sourcing_posting_contact, sourcing_posting_source,"
				+ " sourcing_posting");
		llm.reset();
		llm.configured(false);
		clock.set(NOW);
	}

	// --- Links ----------------------------------------------------------------------------------------------------

	@Test
	void aQualifyingPostingHasThePeopleYouKnowAndTheEngineersSearches() throws Exception {
		UUID posting = posting("Java Developer", "ThoughtMinds System Pvt Ltd", "DRAFTED", "https://example.com/j/1");

		JsonNode referrals = detail(posting).get("referrals");

		assertThat(referrals.get("editable").asBoolean()).isTrue();
		assertThat(referrals.get("candidates")).isEmpty();
		assertThat(referrals.get("candidatesRemoved").asBoolean()).isFalse();
		List<JsonNode> links = list(referrals.get("searchLinks"));
		assertThat(links).extracting(link -> link.get("label").asString())
			.containsExactly("People you know there", "Engineers there");
		URI network = URI.create(links.getFirst().get("url").asString());
		assertThat(network.getHost()).isEqualTo("www.linkedin.com");
		assertThat(query(network)).containsEntry("keywords", "\"ThoughtMinds System\"")
			.containsEntry("network", "[\"F\",\"S\"]");
		assertThat(query(URI.create(links.get(1).get("url").asString()))).containsOnlyKeys("keywords")
			.containsEntry("keywords",
					"\"ThoughtMinds System\" (\"software engineer\" OR developer OR backend OR \"full stack\")");
		assertThat(list(detail(posting("Java Developer", "Gone", "DROPPED", null)).get("referrals").get("searchLinks")))
			.as("none for a dropped posting")
			.isEmpty();
	}

	// --- Add candidate, short note, message -----------------------------------------------------------------------

	@Test
	void anAddedCandidateIsPickedWithANoteAndMessageReadyToCopy() throws Exception {
		UUID posting = posting("Java Developer", "Acme", "DRAFTED", "https://example.com/jobs/acme-1");
		credit(posting, "infopark", "https://infopark.in/jobs/26584", "26584");

		HttpResponse<String> added = send("POST", "/api/contacts/postings/" + posting + "/referrals", RAHUL);

		assertThat(added.statusCode()).as(added.body()).isEqualTo(201);
		JsonNode candidate = JSON.readTree(added.body());
		assertThat(candidate.get("state").asString()).isEqualTo("PICKED");
		assertThat(candidate.get("name").asString()).isEqualTo("Rahul Menon");
		assertThat(candidate.get("profileUrl").asString()).isEqualTo("https://www.linkedin.com/in/rahul");
		UUID id = UUID.fromString(candidate.get("id").asString());
		assertThat(activity(posting)).as("contact activity").isEqualTo(Timestamp.from(NOW));

		JsonNode shown = onlyCandidate(posting);
		assertThat(shown.get("role").asString()).isEqualTo("Senior Engineer");
		JsonNode draft = shown.get("draft");
		assertThat(draft.get("engine").asString()).isEqualTo("FREE");
		assertThat(draft.get("note").asString()).isEqualTo("Hi Rahul, I'm a Java/Spring Boot engineer (3+ yrs, fintech"
				+ " payments) applying for Java Developer at Acme. Would you be open to referring me? Happy to share my"
				+ " resume. Thanks!");
		assertThat(draft.get("note").asString().length()).isLessThanOrEqualTo(199);
		assertThat(draft.get("noteProblem").isNull()).isTrue();
		String message = draft.get("message").asString();
		assertThat(message).startsWith("Hi Rahul,\n\nThanks for connecting. I'm applying for the Java Developer role at"
				+ " Acme (https://example.com/jobs/acme-1) and would really appreciate a referral")
			.contains("React/TypeScript frontends. You're looking for Spring Boot: Java 8, 17 and 21 with Spring Boot")
			.contains("Job ID: 26584. No worries at all")
			.endsWith("Thanks,\nAsha")
			.doesNotContain("{");
		assertThat(draft.get("factId").asString()).isEqualTo("java-spring");
		Map<String, Object> row = draftRow(id);
		assertThat((String) row.get("generated_note")).as("stored with no name").startsWith("Hi {first_name}, ")
			.doesNotContain("Rahul");
		assertThat((String) row.get("generated_message")).startsWith("Hi {first_name},\n").doesNotContain("Rahul");
		assertThat(row.get("profile_version")).isNotNull();
	}

	@Test
	void aProfileLinkMustBeAnHttpsLinkedInLinkAndANameIsRequired() throws Exception {
		UUID posting = posting("Java Developer", "Acme", "SCORED", null);
		String path = "/api/contacts/postings/" + posting + "/referrals";

		assertProblem(send("POST", path, "{\"name\": \"Rahul\", \"profileUrl\": \"http://www.linkedin.com/in/rahul\"}"),
				400);
		assertProblem(send("POST", path, "{\"name\": \"Rahul\", \"profileUrl\": \"https://example.com/in/rahul\"}"), 400);
		assertProblem(send("POST", path, "{\"name\": \"Rahul\", \"profileUrl\": \"javascript:alert(1)\"}"), 400);
		assertProblem(send("POST", path,
				"{\"name\": \"Rahul\", \"profileUrl\": \"https://www.linkedin.com.evil.io/in/rahul\"}"), 400);
		HttpResponse<String> noName = send("POST", path, "{\"name\": \"  \", \"role\": \"Engineer\"}");
		assertProblem(noName, 400);
		assertThat(JSON.readTree(noName.body()).get("detail").asString()).isEqualTo("Name is required.");
		assertThat(count("select count(*) from contacts_referral_candidate")).isZero();
		assertThat(send("POST", path, "{\"name\": \"Rahul\", \"profileUrl\": \"https://in.linkedin.com/in/rahul\"}")
			.statusCode()).isEqualTo(201);
		assertThat(send("POST", path, "{\"name\": \"Anu\"}").statusCode()).as("the link is optional").isEqualTo(201);
	}

	// --- Long note, can't fit ---------------------------------------------------------------------------------------

	@Test
	void aLongNoteIsShortenedWithoutCuttingAWord() throws Exception {
		UUID posting = posting("Senior Backend Engineer - Java | Immediate Joiner", "ThoughtMinds System Pvt Ltd",
				"CONTACTS_READY", "https://example.com/j/2");

		add(posting, RAHUL);

		JsonNode draft = onlyCandidate(posting).get("draft");
		String note = draft.get("note").asString();
		assertThat(note).hasSizeLessThanOrEqualTo(199)
			.isEqualTo("Hi Rahul, I'm a Java/Spring Boot engineer (3+ yrs, fintech payments) applying for Senior Backend"
					+ " Engineer at ThoughtMinds System. Would you be open to referring me? Happy to share my resume."
					+ " Thanks!");
		assertThat(draft.get("message").asString()).as("the message keeps the full names")
			.contains("the Senior Backend Engineer - Java | Immediate Joiner role at ThoughtMinds System Pvt Ltd (");
	}

	@Test
	void aNoteThatCannotFitIsWrittenByHand() throws Exception {
		UUID posting = posting("X".repeat(150), "Acme", "SCORED", "https://example.com/j/3");
		UUID candidate = add(posting, RAHUL);

		JsonNode draft = onlyCandidate(posting).get("draft");

		assertThat(draft.get("note").isNull()).isTrue();
		assertThat(draft.get("generatedNote").isNull()).isTrue();
		assertThat(draft.get("noteProblem").asString())
			.isEqualTo("The note can't fit in 199 characters; edit it by hand");
		String message = draft.get("message").asString();
		assertThat(message).startsWith("Hi Rahul,");
		HttpResponse<String> saved = send("PUT", "/api/drafting/referrals/" + candidate + "/draft",
				JSON.writeValueAsString(Map.of("note", "Hi Rahul, could you refer me for the role at Acme? Thanks!",
						"message", message)));
		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
		assertThat(JSON.readTree(saved.body()).get("note").asString()).startsWith("Hi Rahul, could you refer me");
		assertThat(draftRow(candidate)).containsEntry("edited_message", null);
	}

	// --- Text-only paste ---------------------------------------------------------------------------------------------

	@Test
	void aJobPastedAsTextHasNoLinkAndNoJobId() throws Exception {
		UUID posting = posting("Java Developer", "Acme", "SCORED", null);
		credit(posting, "paste", null, "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");

		add(posting, RAHUL);

		String message = onlyCandidate(posting).get("draft").get("message").asString();
		assertThat(message).contains("the Java Developer role at Acme (the posting) and would")
			.contains("Job ID: not listed. No worries")
			.doesNotContain("e3b0c442");
	}

	// --- Rename -------------------------------------------------------------------------------------------------------

	@Test
	void aRenamedCandidateIsGreetedByTheNewFirstName() throws Exception {
		UUID posting = posting("Java Developer", "Acme", "DRAFTED", "https://example.com/j/4");
		UUID candidate = add(posting, "{\"name\": \"Rahul Menon\"}");
		String storedBefore = (String) draftRow(candidate).get("generated_message");

		HttpResponse<String> renamed = send("PUT", "/api/contacts/referrals/" + candidate,
				"{\"name\": \"Rahul M.\", \"role\": \"Staff Engineer\", \"notes\": \"Met at a meetup\"}");

		assertThat(renamed.statusCode()).as(renamed.body()).isEqualTo(200);
		assertThat(JSON.readTree(renamed.body()).get("state").asString()).as("the state is kept").isEqualTo("PICKED");
		JsonNode shown = onlyCandidate(posting);
		assertThat(shown.get("name").asString()).isEqualTo("Rahul M.");
		assertThat(shown.get("notes").asString()).isEqualTo("Met at a meetup");
		assertThat(shown.get("draft").get("note").asString()).startsWith("Hi Rahul, I'm");
		assertThat(shown.get("draft").get("message").asString()).startsWith("Hi Rahul,\n");
		assertThat(draftRow(candidate).get("generated_message")).as("the generated text never changes")
			.isEqualTo(storedBefore);

		send("PUT", "/api/contacts/referrals/" + candidate, "{\"name\": \"Anu Mathew\"}");
		assertThat(onlyCandidate(posting).get("draft").get("note").asString()).startsWith("Hi Anu, I'm");
	}

	// --- Edits ---------------------------------------------------------------------------------------------------------

	@Test
	void anEditedNoteOver199CharactersIs400AndNothingIsSaved() throws Exception {
		UUID posting = posting("Java Developer", "Acme", "DRAFTED", "https://example.com/j/5");
		UUID candidate = add(posting, RAHUL);
		String message = onlyCandidate(posting).get("draft").get("message").asString();

		HttpResponse<String> tooLong = send("PUT", "/api/drafting/referrals/" + candidate + "/draft",
				JSON.writeValueAsString(Map.of("note", "n".repeat(210), "message", message)));

		assertProblem(tooLong, 400);
		assertThat(JSON.readTree(tooLong.body()).get("detail").asString())
			.isEqualTo("The note is 210 characters; LinkedIn takes at most 199.");
		assertThat(draftRow(candidate)).containsEntry("edited_note", null).containsEntry("edited_message", null);
		assertProblem(send("PUT", "/api/drafting/referrals/" + candidate + "/draft",
				JSON.writeValueAsString(Map.of("note", " ", "message", message))), 400);
		assertThat(send("PUT", "/api/drafting/referrals/" + candidate + "/draft",
				JSON.writeValueAsString(Map.of("note", "n".repeat(199), "message", message))).statusCode())
			.as("199 is fine")
			.isEqualTo(200);
	}

	@Test
	void theUserEditsResetsAndRedraftsTheNoteAndMessage() throws Exception {
		UUID posting = posting("Java Developer", "Acme", "DRAFTED", "https://example.com/j/6");
		UUID candidate = add(posting, RAHUL);
		JsonNode generated = onlyCandidate(posting).get("draft");
		clock.set(NOW.plusSeconds(60));

		HttpResponse<String> saved = send("PUT", "/api/drafting/referrals/" + candidate + "/draft",
				JSON.writeValueAsString(Map.of("note", generated.get("note").asString(), "message",
						"Hi Rahul,\n\nCould you refer me?\n")));

		assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
		JsonNode view = JSON.readTree(saved.body());
		assertThat(view.get("edited").asBoolean()).isTrue();
		assertThat(view.get("message").asString()).isEqualTo("Hi Rahul,\n\nCould you refer me?");
		assertThat(draftRow(candidate)).as("the generated note saved as is no edit").containsEntry("edited_note", null)
			.containsEntry("edited_message", "Hi Rahul,\n\nCould you refer me?");
		assertThat(onlyCandidate(posting).get("draft").get("message").asString())
			.isEqualTo("Hi Rahul,\n\nCould you refer me?");

		HttpResponse<String> reset = send("DELETE", "/api/drafting/referrals/" + candidate + "/draft/edits", null);
		assertThat(reset.statusCode()).isEqualTo(200);
		assertThat(JSON.readTree(reset.body()).get("message").asString()).isEqualTo(generated.get("message").asString());
		assertThat(draftRow(candidate)).containsEntry("edited_message", null);

		UUID draftBefore = (UUID) draftRow(candidate).get("id");
		HttpResponse<String> redrafted = send("POST", "/api/drafting/referrals/" + candidate + "/draft", null);
		assertThat(redrafted.statusCode()).as(redrafted.body()).isEqualTo(200);
		assertThat(draftRow(candidate).get("id")).as("a new draft row").isNotEqualTo(draftBefore);
		assertThat(count("select count(*) from drafting_referral_draft where candidate_id = ?", candidate)).isOne();

		assertProblem(send("PUT", "/api/drafting/referrals/" + UUID.randomUUID() + "/draft",
				"{\"note\": \"x\", \"message\": \"y\"}"), 404);
	}

	@Test
	void theGeneratedTextsCannotBeChangedInTheDatabase() throws Exception {
		UUID candidate = add(posting("Java Developer", "Acme", "DRAFTED", "https://example.com/j/7"), RAHUL);

		org.assertj.core.api.Assertions
			.assertThatThrownBy(() -> jdbc.update(
					"update drafting_referral_draft set generated_note = 'Hi' where candidate_id = ?", candidate))
			.hasMessageContaining("generated fields are never changed");
	}

	// --- State and the tracker ----------------------------------------------------------------------------------------

	@Test
	void theStateIsSavedWithItsTimeAndTheTrackerFiltersAndBadgesIt() throws Exception {
		UUID posting = posting("Java Developer", "Acme", "DRAFTED", "https://example.com/j/8");
		UUID candidate = add(posting, RAHUL);
		UUID other = posting("Kotlin Developer", "Beta", "DRAFTED", "https://example.com/j/9");
		HttpResponse<String> applied = send("POST", "/api/tracking/postings/" + posting + "/applications", null);
		assertThat(applied.statusCode()).as(applied.body()).isEqualTo(201);
		String applicationId = JSON.readTree(applied.body()).get("id").asString();
		send("POST", "/api/tracking/postings/" + other + "/applications", null);
		clock.set(NOW.plusSeconds(3600));

		HttpResponse<String> set = send("PUT", "/api/contacts/referrals/" + candidate + "/state",
				"{\"state\": \"NOTE_SENT\"}");

		assertThat(set.statusCode()).as(set.body()).isEqualTo(200);
		assertThat(JSON.readTree(set.body()).get("state").asString()).isEqualTo("NOTE_SENT");
		assertThat(jdbc.queryForMap("select state, state_changed_at from contacts_referral_candidate where id = ?",
				candidate))
			.containsEntry("state", "NOTE_SENT")
			.containsEntry("state_changed_at", Timestamp.from(NOW.plusSeconds(3600)));
		assertThat(activity(posting)).isEqualTo(Timestamp.from(NOW.plusSeconds(3600)));
		assertThat(onlyCandidate(posting).get("state").asString()).as("candidates stay editable once applied")
			.isEqualTo("NOTE_SENT");

		List<JsonNode> requested = list(get("/api/tracking/applications?referral=requested").get("applications"));
		assertThat(requested).extracting(app -> app.get("id").asString()).containsExactly(applicationId);
		assertThat(requested.getFirst().get("referral").asString()).isEqualTo("REQUESTED");
		assertThat(requested.getFirst().get("status").asString()).as("the status is the user's to set")
			.isEqualTo("APPLIED");
		assertThat(list(get("/api/tracking/applications?referral=referred").get("applications"))).isEmpty();
		List<JsonNode> all = list(get("/api/tracking/applications").get("applications"));
		assertThat(all).hasSize(2);
		assertThat(all).filteredOn(app -> app.get("company").asString().equals("Beta"))
			.singleElement()
			.satisfies(app -> assertThat(app.get("referral").isNull()).isTrue());
		assertProblem(send("GET", "/api/tracking/applications?referral=maybe", null), 400);

		send("PUT", "/api/contacts/referrals/" + candidate + "/state", "{\"state\": \"REFERRED\"}");
		assertThat(list(get("/api/tracking/applications?referral=referred").get("applications")))
			.extracting(app -> app.get("referral").asString())
			.containsExactly("REFERRED");
		assertThat(list(get("/api/tracking/applications?referral=requested").get("applications"))).isEmpty();
		assertThat(jdbc.queryForObject("select status from tracking_application where id = ?::uuid", String.class,
				applicationId)).isEqualTo("APPLIED");
		send("PUT", "/api/contacts/referrals/" + candidate + "/state", "{\"state\": \"PICKED\"}");
		assertThat(onlyCandidate(posting).get("state").asString()).as("any state from any state").isEqualTo("PICKED");
		assertProblem(send("PUT", "/api/contacts/referrals/" + candidate + "/state", "{\"state\": \"SENT\"}"), 400);
		assertProblem(send("PUT", "/api/contacts/referrals/" + candidate + "/state", "{}"), 400);
	}

	@Test
	void theTrackerBadgeIsTheFurthestCandidateAndRequestedCoversEverySentState() throws Exception {
		UUID mixed = posting("Java Developer", "Acme", "DRAFTED", "https://example.com/j/19");
		setState(add(mixed, RAHUL), "CONNECTED");
		setState(add(mixed, "{\"name\": \"Anu Mathew\"}"), "DECLINED");
		UUID messaged = posting("Kotlin Developer", "Beta", "DRAFTED", "https://example.com/j/20");
		setState(add(messaged, RAHUL), "MESSAGE_SENT");
		UUID picked = posting("Scala Developer", "Gamma", "DRAFTED", "https://example.com/j/21");
		add(picked, RAHUL);
		UUID declined = posting("Go Developer", "Delta", "DRAFTED", "https://example.com/j/22");
		setState(add(declined, RAHUL), "DECLINED");
		for (UUID posting : List.of(mixed, messaged, picked, declined)) {
			HttpResponse<String> applied = send("POST", "/api/tracking/postings/" + posting + "/applications", null);
			assertThat(applied.statusCode()).as(applied.body()).isEqualTo(201);
		}

		List<JsonNode> requested = list(get("/api/tracking/applications?referral=requested").get("applications"));

		assertThat(requested).extracting(app -> app.get("company").asString())
			.containsExactlyInAnyOrder("Acme", "Beta");
		assertThat(requested).extracting(app -> app.get("referral").asString()).containsOnly("REQUESTED");
		assertThat(list(get("/api/tracking/applications?referral=referred").get("applications"))).isEmpty();
		Map<String, String> badges = new java.util.HashMap<>();
		list(get("/api/tracking/applications").get("applications"))
			.forEach(app -> badges.put(app.get("company").asString(), app.get("referral").asString()));
		assertThat(badges).containsEntry("Acme", "REQUESTED")
			.containsEntry("Beta", "REQUESTED")
			.containsEntry("Gamma", "PICKED")
			.containsEntry("Delta", "DECLINED");
	}

	// --- Not qualifying, delete ----------------------------------------------------------------------------------------

	@Test
	void aPostingThatIsNotQualifyingOrAppliedTakesNoCandidate() throws Exception {
		UUID dropped = posting("Java Developer", "Acme", "DROPPED", "https://example.com/j/10");

		assertProblem(send("POST", "/api/contacts/postings/" + dropped + "/referrals", RAHUL), 409);
		assertProblem(send("POST", "/api/contacts/postings/" + UUID.randomUUID() + "/referrals", RAHUL), 404);
		assertThat(count("select count(*) from contacts_referral_candidate")).isZero();
		assertThat(detail(dropped).get("referrals").get("editable").asBoolean()).isFalse();
	}

	@Test
	void onceThePostingIsDroppedNoCandidateOrDraftWriteIsTaken() throws Exception {
		UUID posting = posting("Java Developer", "Acme", "DRAFTED", "https://example.com/j/18");
		UUID candidate = add(posting, RAHUL);
		Map<String, Object> candidateBefore = jdbc.queryForMap("select * from contacts_referral_candidate where id = ?",
				candidate);
		Map<String, Object> draftBefore = draftRow(candidate);
		jdbc.update("update sourcing_posting set stage = 'DROPPED', drop_reason = 'USER_DISMISSED' where id = ?",
				posting);
		String path = "/api/contacts/referrals/" + candidate;
		String draftPath = "/api/drafting/referrals/" + candidate + "/draft";

		assertProblem(send("PUT", path, "{\"name\": \"Rahul M.\"}"), 409);
		assertProblem(send("PUT", path + "/state", "{\"state\": \"NOTE_SENT\"}"), 409);
		assertProblem(send("DELETE", path, null), 409);
		assertProblem(send("POST", draftPath, null), 409);
		assertProblem(send("PUT", draftPath,
				JSON.writeValueAsString(Map.of("note", "Hi Rahul, a note.", "message", "Hi Rahul, a message."))), 409);
		assertProblem(send("DELETE", draftPath + "/edits", null), 409);

		assertThat(jdbc.queryForMap("select * from contacts_referral_candidate where id = ?", candidate))
			.isEqualTo(candidateBefore);
		assertThat(draftRow(candidate)).isEqualTo(draftBefore);
		JsonNode referrals = detail(posting).get("referrals");
		assertThat(referrals.get("editable").asBoolean()).isFalse();
		assertThat(list(referrals.get("candidates"))).singleElement()
			.satisfies(shown -> assertThat(shown.get("name").asString()).isEqualTo("Rahul Menon"));
	}

	@Test
	void aDeletedCandidatesEditsAreClearedByRetention() throws Exception {
		UUID posting = posting("Java Developer", "Acme", "DRAFTED", "https://example.com/j/11");
		UUID candidate = add(posting, RAHUL);
		UUID kept = add(posting, "{\"name\": \"Anu Mathew\"}");
		for (UUID id : List.of(candidate, kept)) {
			send("PUT", "/api/drafting/referrals/" + id + "/draft",
					JSON.writeValueAsString(Map.of("note", "Hi, a note by hand.", "message", "Hi Rahul Menon, a message.")));
		}

		assertThat(send("DELETE", "/api/contacts/referrals/" + candidate, null).statusCode()).isEqualTo(204);
		assertThat(list(detail(posting).get("referrals").get("candidates"))).hasSize(1);
		assertProblem(send("DELETE", "/api/contacts/referrals/" + candidate, null), 404);
		draftRetention.purge();

		assertThat(draftRow(candidate)).containsEntry("edited_note", null).containsEntry("edited_message", null);
		assertThat((String) draftRow(candidate).get("generated_message")).doesNotContain("Rahul");
		assertThat(draftRow(kept)).as("an existing candidate's edits stay")
			.containsEntry("edited_note", "Hi, a note by hand.");
	}

	// --- Claude --------------------------------------------------------------------------------------------------------

	@Test
	void withAKeyClaudeWritesTheBridgeIntoTheFactItCites() throws Exception {
		llm.configured(true);
		llm.enqueue(LlmUse.DRAFTING, new ReferralOutput(new MatchPointOutput("messaging", "Kafka work",
				"You need Kafka-based messaging experience:")));
		UUID posting = posting("Java Developer", "Acme", "DRAFTED", "https://example.com/j/12");

		add(posting, RAHUL);

		JsonNode draft = onlyCandidate(posting).get("draft");
		assertThat(draft.get("engine").asString()).isEqualTo("CLAUDE");
		assertThat(draft.get("factId").asString()).isEqualTo("messaging");
		assertThat(draft.get("message").asString())
			.contains("frontends. You need Kafka-based messaging experience: Apache Kafka and MQTT messaging.\n");
		assertThat(llm.requests()).singleElement()
			.satisfies(request -> assertThat(request.prompt()).doesNotContain("Rahul"));
	}

	@Test
	void anUngroundedOrFailedClaudeAnswerFallsBackToTheFreeEngine() throws Exception {
		llm.configured(true);
		llm.enqueue(LlmUse.DRAFTING, new ReferralOutput(new MatchPointOutput("java-spring", "req",
				"You want 5 years of Java:")));
		llm.enqueueFailure(LlmUse.DRAFTING, new LlmException("overloaded", 0, 0, null));
		UUID first = posting("Java Developer", "Acme", "DRAFTED", "https://example.com/j/13");
		UUID second = posting("Java Developer", "Beta", "DRAFTED", "https://example.com/j/14");

		add(first, RAHUL);
		add(second, RAHUL);

		for (UUID posting : List.of(first, second)) {
			JsonNode draft = onlyCandidate(posting).get("draft");
			assertThat(draft.get("engine").asString()).isEqualTo("FREE");
			assertThat(draft.get("message").asString()).contains("You're looking for Spring Boot").doesNotContain("5 years");
		}
	}

	@Test
	void aDraftThatFailsItsChecksLeavesTheCandidateWithoutADraft() throws Exception {
		llm.configured(true);
		ReferralOutput pay = new ReferralOutput(
				new MatchPointOutput("java-spring", "req", "You need salary negotiation:"));
		llm.enqueue(LlmUse.DRAFTING, pay);
		UUID posting = posting("Java Developer", "Acme", "DRAFTED", "https://example.com/j/23");

		UUID candidate = add(posting, RAHUL);

		JsonNode shown = onlyCandidate(posting);
		assertThat(shown.get("name").asString()).isEqualTo("Rahul Menon");
		assertThat(shown.has("draft")).isFalse();
		assertThat(count("select count(*) from drafting_referral_draft")).isZero();

		llm.enqueue(LlmUse.DRAFTING, pay);
		assertProblem(send("POST", "/api/drafting/referrals/" + candidate + "/draft", null), 422);
		assertThat(count("select count(*) from drafting_referral_draft")).isZero();
	}

	// --- Retention -----------------------------------------------------------------------------------------------------

	@Test
	void ninetyDaysAfterTheLastActivityCandidatesGoAndEditsAreCleared() throws Exception {
		UUID posting = posting("Java Developer", "Acme", "DRAFTED", "https://example.com/j/15");
		UUID candidate = add(posting, RAHUL);
		send("PUT", "/api/drafting/referrals/" + candidate + "/draft",
				JSON.writeValueAsString(Map.of("note", "Hi Rahul Menon!", "message", "Hi Rahul Menon, a message.")));
		clock.set(NOW.plus(Duration.ofDays(91)));

		int deleted = contactRetention.purge();
		draftRetention.purge();

		assertThat(deleted).isOne();
		assertThat(count("select count(*) from contacts_referral_candidate")).isZero();
		assertThat(draftRow(candidate)).containsEntry("edited_note", null).containsEntry("edited_message", null);
		JsonNode referrals = detail(posting).get("referrals");
		assertThat(referrals.get("candidates")).isEmpty();
		assertThat(referrals.get("candidatesRemoved").asBoolean()).isTrue();
		assertThat(detail(posting).get("contactsRemoved").asBoolean()).as("it had no contacts").isTrue();

		clock.set(NOW.plus(Duration.ofDays(92)));
		UUID anu = add(posting, "{\"name\": \"Anu\"}");
		assertThat(send("DELETE", "/api/contacts/referrals/" + anu, null).statusCode()).isEqualTo(204);
		JsonNode after = detail(posting).get("referrals");
		assertThat(after.get("candidates")).isEmpty();
		assertThat(after.get("candidatesRemoved").asBoolean()).as("new activity ends the notice, with none left")
			.isFalse();
	}

	@Test
	void aPurgedPostingThatHadOnlyAHiringContactSaysNothingOfCandidates() throws Exception {
		UUID posting = posting("Java Developer", "Acme", "DRAFTED", "https://example.com/j/17");
		HttpResponse<String> contact = send("POST", "/api/contacts/postings/" + posting + "/contacts",
				"{\"name\": \"Anu\", \"email\": \"hr@acme.example\"}");
		assertThat(contact.statusCode()).as(contact.body()).isEqualTo(201);
		clock.set(NOW.plus(Duration.ofDays(91)));

		contactRetention.purge();

		JsonNode detail = detail(posting);
		assertThat(detail.get("contactsRemoved").asBoolean()).isTrue();
		assertThat(detail.get("referrals").get("candidates")).isEmpty();
		assertThat(detail.get("referrals").get("candidatesRemoved").asBoolean()).isFalse();
	}

	@Test
	void aPostingWithNoActivityIn90DaysButRecentCandidatesKeepsThem() throws Exception {
		UUID posting = posting("Java Developer", "Acme", "DRAFTED", "https://example.com/j/16");
		add(posting, RAHUL);
		clock.set(NOW.plus(Duration.ofDays(89)));

		contactRetention.purge();

		assertThat(count("select count(*) from contacts_referral_candidate")).isOne();
		assertThat(detail(posting).get("referrals").get("candidatesRemoved").asBoolean()).isFalse();
	}

	// --- Helpers -------------------------------------------------------------------------------------------------------

	private UUID add(UUID posting, String body) throws Exception {
		HttpResponse<String> added = send("POST", "/api/contacts/postings/" + posting + "/referrals", body);
		assertThat(added.statusCode()).as(added.body()).isEqualTo(201);
		return UUID.fromString(JSON.readTree(added.body()).get("id").asString());
	}

	private void setState(UUID candidate, String state) throws Exception {
		HttpResponse<String> set = send("PUT", "/api/contacts/referrals/" + candidate + "/state",
				"{\"state\": \"" + state + "\"}");
		assertThat(set.statusCode()).as(set.body()).isEqualTo(200);
	}

	private JsonNode onlyCandidate(UUID posting) throws Exception {
		List<JsonNode> candidates = list(detail(posting).get("referrals").get("candidates"));
		assertThat(candidates).hasSize(1);
		return candidates.getFirst();
	}

	private JsonNode detail(UUID posting) throws Exception {
		return get("/api/inbox/postings/" + posting);
	}

	private Map<String, Object> draftRow(UUID candidateId) {
		return jdbc.queryForMap("select * from drafting_referral_draft where candidate_id = ?", candidateId);
	}

	private Timestamp activity(UUID posting) {
		return jdbc.queryForObject("select last_activity_at from contacts_posting_state where posting_id = ?",
				Timestamp.class, posting);
	}

	private UUID posting(String title, String company, String stage, String url) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, normalized_company, normalized_title,
				    normalized_location, first_seen_at, stage, drop_reason)
				values (?, ?, ?, ?, ?, 'REMOTE', 'Anywhere', '{}', 'PUBLISHED', ?, lower(?), lower(?), 'anywhere', ?, ?,
				    ?)""", id, url, url, company, title, DESCRIPTION, company, title, Timestamp.from(NOW.minusSeconds(3600)),
				stage, "DROPPED".equals(stage) ? "USER_DISMISSED" : null);
		return id;
	}

	private void credit(UUID postingId, String source, String url, String externalId) {
		jdbc.update("""
				insert into sourcing_posting_source (id, posting_id, source_name, source_url, external_id, posted_at,
				    first_seen_at)
				values (gen_random_uuid(), ?, ?, ?, ?, null, ?)""", postingId, source, url, externalId,
				Timestamp.from(NOW.minusSeconds(3600)));
	}

	private static Map<String, String> query(URI uri) {
		Map<String, String> params = new java.util.LinkedHashMap<>();
		for (String pair : uri.getRawQuery().split("&")) {
			String[] parts = pair.split("=", 2);
			params.put(parts[0], URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
		}
		return params;
	}

	private static List<JsonNode> list(JsonNode array) {
		List<JsonNode> items = new ArrayList<>();
		array.forEach(items::add);
		return items;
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

	private static void assertProblem(HttpResponse<String> response, int status) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("application/problem+json"));
	}

	private int count(String sql, Object... args) {
		Integer count = jdbc.queryForObject(sql, Integer.class, args);
		return count == null ? 0 : count;
	}

}

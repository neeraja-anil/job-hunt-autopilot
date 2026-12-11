package com.jobhunt.tracking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.contacts.ContactsTestConfig;
import com.jobhunt.platform.SettableClock;
import com.jobhunt.tracking.retention.ApplicationContactRetention;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The application tracker (story 9), over HTTP against real Postgres: manual add with and without a matching posting,
 * "Mark as applied", the one-open-application rule, status changes and their append-only history, edit, remove,
 * search and filters, the 400 / 404 / 409 answers, and the 90-day contact retention.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, ContactsTestConfig.class })
class TrackingIT {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final Instant NOW = ContactsTestConfig.NOW;

	/** {@link #NOW} is 08:30 IST on this date. */
	private static final String TODAY = "2026-11-04";

	private final HttpClient client = HttpClient.newHttpClient();

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private SettableClock clock;

	@Autowired
	private ApplicationContactRetention retention;

	@BeforeEach
	void startEmpty() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, contacts_contact, contacts_posting_state,"
				+ " contacts_suppressed_value, scoring_score, sourcing_posting_contact, sourcing_posting_source,"
				+ " sourcing_posting");
		clock.set(NOW);
	}

	@Test
	void aManualApplicationMatchingNoPostingIsStoredUnlinkedWithItsFirstHistoryRow() throws Exception {
		HttpResponse<String> added = send("POST", "/api/tracking/applications",
				"{\"company\": \" Acme \", \"title\": \"Java Dev\", \"status\": \"APPLIED\"}");

		assertThat(added.statusCode()).as(added.body()).isEqualTo(201);
		JsonNode application = JSON.readTree(added.body());
		assertThat(application.get("postingId").isNull()).isTrue();
		assertThat(application.get("company").asString()).isEqualTo("Acme");
		assertThat(application.get("title").asString()).isEqualTo("Java Dev");
		assertThat(application.get("status").asString()).isEqualTo("APPLIED");
		assertThat(application.get("appliedAt").asString()).as("today in IST").isEqualTo(TODAY);
		assertThat(application.get("channel").asString()).isEqualTo("PORTAL");
		assertThat(application.get("workMode").asString()).isEqualTo("UNKNOWN");
		assertThat(application.get("resumeHash").isNull()).isTrue();
		assertThat(application.get("contactNotFound").asBoolean()).isFalse();
		assertThat(application.get("contactsRemoved").asBoolean()).isFalse();
		assertThat(history(application)).containsExactly("APPLIED USER 2026-11-04T08:30:00+05:30");
		assertThat(count("select count(*) from tracking_status_history")).isOne();
	}

	@Test
	void aManualApplicationMatchingARecentPostingLinksItAndMovesItToApplied() throws Exception {
		UUID posting = posting("SCORED", "Simelabs Pvt Ltd", "Java Developer", "Kochi", Duration.ofDays(3));
		UUID old = posting("SCORED", "Nuvento", "Java Developer", "Kochi", Duration.ofDays(31));

		JsonNode linked = created(send("POST", "/api/tracking/applications", """
				{"company": "simelabs", "title": "Java developer", "location": "Kochi", "status": "APPLIED",
				 "channel": "EMAIL", "workMode": "HYBRID", "appliedAt": "2026-11-02"}"""));
		JsonNode unlinked = created(send("POST", "/api/tracking/applications",
				"{\"company\": \"Nuvento\", \"title\": \"Java Developer\", \"location\": \"Kochi\", \"status\": \"APPLIED\"}"));

		assertThat(linked.get("postingId").asString()).isEqualTo(posting.toString());
		assertThat(linked.get("channel").asString()).isEqualTo("EMAIL");
		assertThat(linked.get("appliedAt").asString()).isEqualTo("2026-11-02");
		assertThat(stage(posting)).isEqualTo("APPLIED");
		assertThat(lastContactActivity(posting)).as("creation is contact activity").isEqualTo(Timestamp.from(NOW));
		assertThat(unlinked.get("postingId").isNull()).as("first seen more than 30 days ago").isTrue();
		assertThat(stage(old)).isEqualTo("SCORED");
		assertThat(count("select count(*) from sourcing_posting")).as("no posting is created").isEqualTo(2);
	}

	@Test
	void anApplicationLinkedToATerminalPostingLeavesItUnchanged() throws Exception {
		UUID dropped = posting("DROPPED", "Acme", "Java Developer", "Kochi", Duration.ofDays(1));

		JsonNode application = created(send("POST", "/api/tracking/applications",
				"{\"postingId\": \"" + dropped + "\", \"company\": \"Acme\", \"title\": \"Java Developer\","
						+ " \"status\": \"APPLIED\"}"));

		assertThat(application.get("postingId").asString()).isEqualTo(dropped.toString());
		assertThat(stage(dropped)).isEqualTo("DROPPED");
	}

	@Test
	void markAsAppliedPrefillsFromThePostingAndItsFirstContactAndTheDetailShowsIt() throws Exception {
		UUID posting = posting("CONTACTS_READY", "Simelabs", "Java Developer", "Kochi", Duration.ofHours(1));
		contact(posting, "EXTRACTED", null, "hr@x.com", null);
		contact(posting, "USER", "Anu", "anu@x.com", "+919847012345");
		assertThat(ids(list("/api/inbox/postings?view=today"))).contains(posting.toString());

		JsonNode application = created(send("POST", "/api/tracking/postings/" + posting + "/applications", null));

		assertThat(application.get("postingId").asString()).isEqualTo(posting.toString());
		assertThat(application.get("company").asString()).isEqualTo("Simelabs");
		assertThat(application.get("title").asString()).isEqualTo("Java Developer");
		assertThat(application.get("jobUrl").asString()).isEqualTo("https://apply.example.com/" + posting);
		assertThat(application.get("workMode").asString()).isEqualTo("HYBRID");
		assertThat(application.get("location").asString()).isEqualTo("Kochi");
		assertThat(application.get("channel").asString()).isEqualTo("PORTAL");
		assertThat(application.get("appliedAt").asString()).isEqualTo(TODAY);
		assertThat(application.get("contactEmail").asString()).isEqualTo("hr@x.com");
		assertThat(application.get("contactName").isNull()).isTrue();
		assertThat(history(application)).containsExactly("APPLIED USER 2026-11-04T08:30:00+05:30");
		assertThat(stage(posting)).isEqualTo("APPLIED");
		assertThat(ids(list("/api/inbox/postings?view=today"))).as("the posting leaves Today")
			.doesNotContain(posting.toString());

		JsonNode inTracker = tracker("").get("applications");
		assertThat(ids(inTracker)).containsExactly(application.get("id").asString());
		assertThat(inTracker.get(0).get("contactEmail").asString()).isEqualTo("hr@x.com");
		JsonNode onPosting = postingDetail(posting).get("application");
		assertThat(onPosting.get("id").asString()).isEqualTo(application.get("id").asString());
		assertThat(onPosting.get("appliedAt").asString()).isEqualTo(TODAY);
		assertThat(onPosting.get("status").asString()).isEqualTo("APPLIED");
	}

	@Test
	void markAsAppliedOnAPostingWithNoContactCarriesItsNotFoundMark() throws Exception {
		UUID posting = posting("CONTACTS_READY", "Simelabs", "Java Developer", "Kochi", Duration.ofHours(1));
		jdbc.update("insert into contacts_posting_state (posting_id, not_found_at, last_activity_at) values (?, ?, ?)",
				posting, Timestamp.from(NOW.minusSeconds(60)), Timestamp.from(NOW.minusSeconds(60)));

		JsonNode application = created(send("POST", "/api/tracking/postings/" + posting + "/applications", null));

		assertThat(application.get("contactNotFound").asBoolean()).isTrue();
		assertThat(lastContactActivity(posting)).isEqualTo(Timestamp.from(NOW));
		assertProblem(send("POST", "/api/tracking/postings/" + UUID.randomUUID() + "/applications", null), 404);
	}

	@Test
	void aPostingWithNoApplicationHasNoApplicationOnItsDetail() throws Exception {
		UUID posting = posting("SCORED", "Simelabs", "Java Developer", "Kochi", Duration.ofHours(1));

		assertThat(postingDetail(posting).has("application")).isFalse();
	}

	@Test
	void aSecondOpenApplicationForAPostingIsRefusedWith409() throws Exception {
		UUID posting = posting("SCORED", "Simelabs", "Java Developer", "Kochi", Duration.ofHours(1));
		JsonNode first = created(send("POST", "/api/tracking/postings/" + posting + "/applications", null));
		status(first, "INTERVIEWING");

		assertProblem(send("POST", "/api/tracking/postings/" + posting + "/applications", null), 409);
		assertProblem(send("POST", "/api/tracking/applications", "{\"postingId\": \"" + posting
				+ "\", \"company\": \"Simelabs\", \"title\": \"Java Developer\", \"status\": \"APPLIED\"}"), 409);
		assertThat(count("select count(*) from tracking_application")).isOne();
		assertThat(count("select count(*) from tracking_status_history")).isEqualTo(2);
	}

	@Test
	void anAutoMatchedPostingWhoseSlotIsTakenOrThatIsNotQualifyingIsLeftUnlinked() throws Exception {
		UUID taken = posting("SCORED", "Simelabs", "Java Developer", "Kochi", Duration.ofHours(1));
		created(send("POST", "/api/tracking/applications", "{\"postingId\": \"" + taken
				+ "\", \"company\": \"Simelabs\", \"title\": \"Java Developer\", \"status\": \"INTERVIEWING\"}"));
		UUID dropped = posting("DROPPED", "Nuvento", "Java Developer", "Kochi", Duration.ofDays(1));

		JsonNode slotTaken = created(send("POST", "/api/tracking/applications",
				"{\"company\": \"Simelabs\", \"title\": \"Java Developer\", \"location\": \"Kochi\","
						+ " \"status\": \"REFERRED\"}"));
		JsonNode notQualifying = created(send("POST", "/api/tracking/applications",
				"{\"company\": \"Nuvento\", \"title\": \"Java Developer\", \"location\": \"Kochi\","
						+ " \"status\": \"APPLIED\"}"));

		assertThat(slotTaken.get("postingId").isNull()).isTrue();
		assertThat(notQualifying.get("postingId").isNull()).isTrue();
		assertThat(stage(dropped)).isEqualTo("DROPPED");
		assertProblem(send("POST", "/api/tracking/applications", "{\"postingId\": \"" + taken
				+ "\", \"company\": \"Simelabs\", \"title\": \"Java Developer\", \"status\": \"APPLIED\"}"),
				409);
		assertThat(count("select count(*) from tracking_application")).isEqualTo(3);
	}

	@Test
	void markAsAppliedIsRefusedWith409OnAPostingThatIsNotQualifying() throws Exception {
		UUID dropped = posting("DROPPED", "Simelabs", "Java Developer", "Kochi", Duration.ofHours(1));
		UUID attention = posting("NEEDS_ATTENTION", "Nuvento", "Java Developer", "Kochi", Duration.ofHours(1));

		assertProblem(send("POST", "/api/tracking/postings/" + dropped + "/applications", null), 409);
		assertProblem(send("POST", "/api/tracking/postings/" + attention + "/applications", null), 409);

		assertThat(count("select count(*) from tracking_application")).isZero();
		assertThat(stage(dropped)).isEqualTo("DROPPED");
		assertThat(stage(attention)).isEqualTo("NEEDS_ATTENTION");
	}

	@Test
	void markAsAppliedKeepsThePrefillWithinTheTrackersLimits() throws Exception {
		UUID posting = posting("CONTACTS_READY", "C".repeat(250), "T".repeat(350), "L".repeat(250),
				Duration.ofHours(1));
		jdbc.update("update sourcing_posting set apply_url = ?, url = ? where id = ?",
				"https://example.com/" + "x".repeat(2100), "ftp://example.com/job", posting);
		contact(posting, "EXTRACTED", "N".repeat(250), "not-an-email", "12");

		JsonNode application = created(send("POST", "/api/tracking/postings/" + posting + "/applications", null));

		assertThat(application.get("company").asString()).hasSize(200);
		assertThat(application.get("title").asString()).hasSize(300);
		assertThat(application.get("location").asString()).hasSize(200);
		assertThat(application.get("contactName").asString()).hasSize(200);
		assertThat(application.get("jobUrl").isNull()).as("too long to keep whole; the other is not http(s)")
			.isTrue();
		assertThat(application.get("contactEmail").isNull()).isTrue();
		assertThat(application.get("contactPhone").isNull()).isTrue();
		HttpResponse<String> edited = send("PUT", "/api/tracking/applications/" + application.get("id").asString(),
				"{\"company\": \"" + application.get("company").asString() + "\", \"title\": \""
						+ application.get("title").asString() + "\", \"location\": \""
						+ application.get("location").asString() + "\", \"contactName\": \""
						+ application.get("contactName").asString() + "\"}");
		assertThat(edited.statusCode()).as("the prefill edits back unchanged").isEqualTo(200);
	}

	@Test
	void afterATerminalStatusANewApplicationForThePostingIsAllowed() throws Exception {
		UUID posting = posting("SCORED", "Simelabs", "Java Developer", "Kochi", Duration.ofHours(1));
		JsonNode first = created(send("POST", "/api/tracking/postings/" + posting + "/applications", null));
		status(first, "REJECTED");

		JsonNode second = created(send("POST", "/api/tracking/applications", "{\"postingId\": \"" + posting
				+ "\", \"company\": \"Simelabs\", \"title\": \"Java Developer\", \"status\": \"APPLIED\"}"));

		assertThat(second.get("postingId").asString()).isEqualTo(posting.toString());
		assertThat(postingDetail(posting).get("application").get("id").asString()).as("the open one")
			.isEqualTo(second.get("id").asString());
		assertProblem(send("PUT", "/api/tracking/applications/" + first.get("id").asString() + "/status",
				"{\"status\": \"INTERVIEWING\"}"), 409);
		assertThat(detail(first).get("status").asString()).isEqualTo("REJECTED");
	}

	@Test
	void aStatusChangeSetsTheStatusAndAppendsToTheHistory() throws Exception {
		UUID posting = posting("SCORED", "Simelabs", "Java Developer", "Kochi", Duration.ofHours(1));
		JsonNode application = created(send("POST", "/api/tracking/postings/" + posting + "/applications", null));
		clock.set(NOW.plus(Duration.ofDays(2)));

		JsonNode changed = status(application, "INTERVIEWING");

		assertThat(changed.get("status").asString()).isEqualTo("INTERVIEWING");
		assertThat(history(changed)).containsExactly("INTERVIEWING USER 2026-11-06T08:30:00+05:30",
				"APPLIED USER 2026-11-04T08:30:00+05:30");
		assertThat(lastContactActivity(posting)).as("a status change is contact activity")
			.isEqualTo(Timestamp.from(NOW.plus(Duration.ofDays(2))));
		assertThat(tracker("").get("applications").get(0).get("status").asString()).isEqualTo("INTERVIEWING");
		assertThat(postingDetail(posting).get("application").get("status").asString()).isEqualTo("INTERVIEWING");

		JsonNode reopened = status(status(changed, "NO_RESPONSE"), "REPLIED");
		assertThat(reopened.get("status").asString()).as("No response can be moved on").isEqualTo("REPLIED");
		assertThat(reopened.get("history").size()).isEqualTo(4);
	}

	@Test
	void theSameStatusIsRefusedWith400() throws Exception {
		JsonNode application = created(send("POST", "/api/tracking/applications",
				"{\"company\": \"Acme\", \"title\": \"Java Dev\", \"status\": \"INTERVIEWING\"}"));
		String path = "/api/tracking/applications/" + application.get("id").asString() + "/status";

		assertProblem(send("PUT", path, "{\"status\": \"INTERVIEWING\"}"), 400);
		assertProblem(send("PUT", path, "{}"), 400);
		assertProblem(send("PUT", path, "{\"status\": \"HIRED\"}"), 400);
		assertProblem(send("PUT", "/api/tracking/applications/" + UUID.randomUUID() + "/status",
				"{\"status\": \"OFFER\"}"), 404);
		assertThat(count("select count(*) from tracking_status_history")).isOne();
	}

	@Test
	void theDatabaseRefusesToUpdateOrDeleteAHistoryRow() throws Exception {
		created(send("POST", "/api/tracking/applications",
				"{\"company\": \"Acme\", \"title\": \"Java Dev\", \"status\": \"APPLIED\"}"));

		assertThatThrownBy(() -> jdbc.update("update tracking_status_history set status = 'OFFER'"))
			.isInstanceOf(DataAccessException.class)
			.hasMessageContaining("never updated or deleted");
		assertThatThrownBy(() -> jdbc.update("delete from tracking_status_history"))
			.isInstanceOf(DataAccessException.class)
			.hasMessageContaining("never updated or deleted");
		assertThat(jdbc.queryForObject("select status from tracking_status_history", String.class)).isEqualTo("APPLIED");
	}

	@Test
	void aRemovedApplicationIsHiddenEverywhereAndFreesItsSlot() throws Exception {
		UUID posting = posting("SCORED", "Simelabs", "Java Developer", "Kochi", Duration.ofHours(1));
		JsonNode application = created(send("POST", "/api/tracking/postings/" + posting + "/applications", null));
		String path = "/api/tracking/applications/" + application.get("id").asString();

		assertThat(send("DELETE", path, null).statusCode()).isEqualTo(204);

		assertProblem(send("GET", path, null), 404);
		assertProblem(send("DELETE", path, null), 404);
		assertProblem(send("PUT", path + "/status", "{\"status\": \"OFFER\"}"), 404);
		assertProblem(send("PUT", path, "{\"company\": \"Simelabs\", \"title\": \"Java Developer\"}"), 404);
		assertThat(tracker("").get("applications").size()).isZero();
		assertThat(tracker("").get("companies").size()).isZero();
		assertThat(postingDetail(posting).has("application")).isFalse();
		assertThat(stage(posting)).as("the posting stays applied").isEqualTo("APPLIED");
		assertThat(count("select count(*) from tracking_application where removed_at is not null"))
			.as("a soft delete").isOne();

		JsonNode again = created(send("POST", "/api/tracking/applications", "{\"postingId\": \"" + posting
				+ "\", \"company\": \"Simelabs\", \"title\": \"Java Developer\", \"status\": \"APPLIED\"}"));
		assertThat(again.get("postingId").asString()).as("the slot is freed").isEqualTo(posting.toString());
	}

	@Test
	void removingAnApplicationClearsItsContact() throws Exception {
		String id = add("Acme", "Java Developer", "Kochi", "APPLIED", "Anu", "hr@acme.in");
		clock.set(NOW.plusSeconds(60));

		assertThat(send("DELETE", "/api/tracking/applications/" + id, null).statusCode()).isEqualTo(204);

		assertThat(jdbc.queryForMap("select contact_name, contact_role, contact_email, contact_phone,"
				+ " contact_removed_at, company from tracking_application where id = ?", UUID.fromString(id)))
			.containsEntry("contact_name", null)
			.containsEntry("contact_email", null)
			.containsEntry("contact_removed_at", Timestamp.from(NOW.plusSeconds(60)))
			.containsEntry("company", "Acme");
	}

	@Test
	void anOpenApplicationIsShownOnThePostingOverALaterFinalOne() throws Exception {
		UUID posting = posting("SCORED", "Simelabs", "Java Developer", "Kochi", Duration.ofHours(1));
		JsonNode open = created(send("POST", "/api/tracking/applications", "{\"postingId\": \"" + posting
				+ "\", \"company\": \"Simelabs\", \"title\": \"Java Developer\", \"status\": \"APPLIED\","
				+ " \"appliedAt\": \"2026-11-01\"}"));
		clock.set(NOW.plusSeconds(60));
		created(send("POST", "/api/tracking/applications", "{\"postingId\": \"" + posting
				+ "\", \"company\": \"Simelabs\", \"title\": \"Java Developer\", \"status\": \"REJECTED\","
				+ " \"appliedAt\": \"2026-11-04\"}"));

		JsonNode shown = postingDetail(posting).get("application");

		assertThat(shown.get("id").asString()).isEqualTo(open.get("id").asString());
		assertThat(shown.get("status").asString()).isEqualTo("APPLIED");
	}

	@Test
	void theTextSearchMatchesCompanyRoleLocationAndContactNameCaseInsensitively() throws Exception {
		String acme = add("ACME Corp", "Java Developer", "Kochi", "APPLIED", null, null);
		String byRole = add("Nuvento", "Backend Engineer (Java)", "Remote", "APPLIED", null, null);
		String byContact = add("Zoho", "Developer", "Chennai", "APPLIED", "Priya Acmeson", null);
		String byLocation = add("Simelabs", "Developer", "Kakkanad, Kochi", "APPLIED", null, null);

		assertThat(ids(tracker("q=acme").get("applications"))).containsExactlyInAnyOrder(acme, byContact);
		assertThat(ids(tracker("q=JAVA").get("applications"))).containsExactlyInAnyOrder(acme, byRole);
		assertThat(ids(tracker("q=kochi").get("applications"))).containsExactlyInAnyOrder(acme, byLocation);
		assertThat(ids(tracker("q=" + URLEncoder.encode("100%", StandardCharsets.UTF_8)).get("applications")))
			.isEmpty();
		assertThat(ids(tracker("").get("applications"))).hasSize(4);
	}

	@Test
	void filtersCombineStatusesCompanyWorkModeAndContactEmail() throws Exception {
		String interviewingWithEmail = add("Acme", "Java Developer", "Kochi", "INTERVIEWING", null, "hr@acme.in");
		add("Acme", "Java Developer II", "Kochi", "INTERVIEWING", "Anu", null);
		String appliedWithEmail = add("Zoho", "Developer", "Chennai", "APPLIED", null, "jobs@zoho.com");
		clock.set(NOW.plusSeconds(60));
		String offer = add("acme", "Lead", "Remote", "OFFER", null, "lead@acme.in");
		String remote = created(send("PUT", "/api/tracking/applications/" + offer, "{\"company\": \"acme\","
				+ " \"title\": \"Lead\", \"location\": \"Remote\", \"workMode\": \"REMOTE\","
				+ " \"contactEmail\": \"lead@acme.in\"}"), 200).get("id").asString();

		assertThat(ids(tracker("status=INTERVIEWING&hasContactEmail=true").get("applications")))
			.containsExactly(interviewingWithEmail);
		assertThat(ids(tracker("status=APPLIED&status=OFFER").get("applications")))
			.containsExactlyInAnyOrder(appliedWithEmail, offer);
		assertThat(tracker("company=ACME").get("applications").size()).as("case-insensitive").isEqualTo(3);
		assertThat(ids(tracker("hasContactEmail=true&company=acme").get("applications")))
			.containsExactlyInAnyOrder(interviewingWithEmail, offer);
		assertThat(strings(tracker("").get("companies")))
			.as("each company once").containsExactly("Acme", "Zoho");
		assertProblem(send("GET", "/api/tracking/applications?status=HIRED", null), 400);
		assertThat(tracker("status=").get("applications").size()).as("an empty status is ignored").isEqualTo(4);
		assertThat(ids(tracker("workMode=REMOTE").get("applications"))).as("only the remote one").containsExactly(remote);
	}

	@Test
	void theListIsNewestAppliedFirst() throws Exception {
		String older = created(send("POST", "/api/tracking/applications", "{\"company\": \"A\", \"title\": \"Dev\","
				+ " \"status\": \"APPLIED\", \"appliedAt\": \"2026-10-01\"}")).get("id").asString();
		String newest = created(send("POST", "/api/tracking/applications",
				"{\"company\": \"B\", \"title\": \"Dev\", \"status\": \"APPLIED\"}")).get("id").asString();
		String middle = created(send("POST", "/api/tracking/applications", "{\"company\": \"C\", \"title\": \"Dev\","
				+ " \"status\": \"APPLIED\", \"appliedAt\": \"2026-10-20\"}")).get("id").asString();

		assertThat(ids(tracker("").get("applications"))).containsExactly(newest, middle, older);
	}

	@Test
	void missingOrInvalidFieldsAreRefusedWith400() throws Exception {
		String path = "/api/tracking/applications";

		HttpResponse<String> noCompany = send("POST", path, "{\"title\": \"Java Dev\", \"status\": \"APPLIED\"}");
		assertProblem(noCompany, 400);
		assertThat(JSON.readTree(noCompany.body()).get("detail").asString()).isEqualTo("Company is required.");
		assertProblem(send("POST", path, "{\"company\": \"Acme\", \"status\": \"APPLIED\"}"), 400);
		HttpResponse<String> noStatus = send("POST", path, "{\"company\": \"Acme\", \"title\": \"Java Dev\"}");
		assertProblem(noStatus, 400);
		assertThat(JSON.readTree(noStatus.body()).get("detail").asString()).isEqualTo("Status is required.");
		assertProblem(send("POST", path, "{\"company\": \"  \", \"title\": \"Java Dev\", \"status\": \"APPLIED\"}"),
				400);
		assertProblem(send("POST", path, "{\"company\": \"Acme\", \"title\": \"Dev\", \"status\": \"APPLIED\","
				+ " \"contactEmail\": \"hr@\"}"), 400);
		assertProblem(send("POST", path, "{\"company\": \"Acme\", \"title\": \"Dev\", \"status\": \"APPLIED\","
				+ " \"contactPhone\": \"after 5pm\"}"), 400);
		assertProblem(send("POST", path, "{\"company\": \"Acme\", \"title\": \"Dev\", \"status\": \"APPLIED\","
				+ " \"jobUrl\": \"javascript:alert(1)\"}"), 400);
		assertProblem(send("POST", path, "{\"company\": \"Acme\", \"title\": \"Dev\", \"status\": \"APPLIED\","
				+ " \"appliedAt\": \"2026-11-05\"}"), 400);
		assertProblem(send("POST", path, "{\"company\": \"Acme\", \"title\": \"Dev\", \"status\": \"APPLIED\","
				+ " \"contactNotFound\": true, \"contactName\": \"Anu\"}"), 400);
		assertProblem(send("POST", path, "{\"company\": \"" + "x".repeat(201)
				+ "\", \"title\": \"Dev\", \"status\": \"APPLIED\"}"), 400);
		assertProblem(send("POST", path, "{\"company\": \"Acme\", \"title\": \"Dev\", \"status\": \"HIRED\"}"), 400);
		assertProblem(send("POST", path, "{\"postingId\": \"" + UUID.randomUUID()
				+ "\", \"company\": \"Acme\", \"title\": \"Dev\", \"status\": \"APPLIED\"}"), 400);
		assertThat(count("select count(*) from tracking_application")).isZero();

		JsonNode stored = created(send("POST", path, "{\"company\": \"Acme\", \"title\": \"Dev\", \"status\": \"APPLIED\","
				+ " \"contactEmail\": \"HR@Acme.in\", \"contactPhone\": \" +91 98470  12345 \","
				+ " \"jobUrl\": \"https://acme.in/jobs/1\"}"));
		assertThat(stored.get("contactEmail").asString()).isEqualTo("hr@acme.in");
		assertThat(stored.get("contactPhone").asString()).isEqualTo("+91 98470 12345");
	}

	@Test
	void anEditReplacesTheFieldsOtherThanTheStatus() throws Exception {
		JsonNode application = created(send("POST", "/api/tracking/applications", """
				{"company": "Acme", "title": "Java Dev", "status": "INTERVIEWING", "appliedAt": "2026-10-30",
				 "channel": "EMAIL", "contactName": "Anu"}"""));
		String path = "/api/tracking/applications/" + application.get("id").asString();

		HttpResponse<String> edited = send("PUT", path, """
				{"company": "Acme Corp", "title": "Java Developer", "workMode": "REMOTE", "location": "Remote",
				 "contactEmail": "hr@acme.in", "jobUrl": "https://acme.in/jobs/1"}""");

		assertThat(edited.statusCode()).as(edited.body()).isEqualTo(200);
		JsonNode after = JSON.readTree(edited.body());
		assertThat(after.get("company").asString()).isEqualTo("Acme Corp");
		assertThat(after.get("title").asString()).isEqualTo("Java Developer");
		assertThat(after.get("workMode").asString()).isEqualTo("REMOTE");
		assertThat(after.get("location").asString()).isEqualTo("Remote");
		assertThat(after.get("jobUrl").asString()).isEqualTo("https://acme.in/jobs/1");
		assertThat(after.get("contactName").isNull()).as("replaced").isTrue();
		assertThat(after.get("contactEmail").asString()).isEqualTo("hr@acme.in");
		assertThat(after.get("appliedAt").asString()).as("absent keeps it").isEqualTo("2026-10-30");
		assertThat(after.get("channel").asString()).as("absent keeps it").isEqualTo("EMAIL");
		assertThat(after.get("status").asString()).isEqualTo("INTERVIEWING");
		assertThat(after.get("history").size()).as("an edit is not a status change").isOne();
		JsonNode kept = created(send("PUT", path, "{\"company\": \"Acme Corp\", \"title\": \"Java Developer\"}"),
				200);
		assertThat(kept.get("workMode").asString()).as("absent keeps the work mode").isEqualTo("REMOTE");
		assertProblem(send("PUT", path, "{\"company\": \"\", \"title\": \"Dev\"}"), 400);
		assertProblem(send("PUT", "/api/tracking/applications/" + UUID.randomUUID(),
				"{\"company\": \"Acme\", \"title\": \"Dev\"}"), 404);
	}

	@Test
	void retentionClearsTheContactOnceTheLatestStatusChangeIsMoreThan90DaysOld() throws Exception {
		clock.set(NOW.minus(Duration.ofDays(91)));
		String old = add("Acme", "Java Developer", "Kochi", "APPLIED", "Anu", "hr@acme.in");
		jdbc.update("update tracking_application set contact_role = 'TA Lead', contact_phone = '+919847012345'"
				+ " where id = ?", UUID.fromString(old));
		String removed = add("Gone", "Java Developer", "Kochi", "APPLIED", "Ravi", "ravi@gone.in");
		assertThat(send("DELETE", "/api/tracking/applications/" + removed, null).statusCode()).isEqualTo(204);
		String changedSince = add("Zoho", "Developer", "Chennai", "APPLIED", "Priya", "jobs@zoho.com");
		clock.set(NOW.minus(Duration.ofDays(89)));
		String recent = add("Nuvento", "Developer", "Kochi", "APPLIED", "Meera", "meera@nuvento.com");
		status(detail(changedSince), "INTERVIEWING");
		clock.set(NOW);

		assertThat(retention.purge()).as("the old one; the removed one was cleared when removed").isEqualTo(1);

		JsonNode cleared = detail(old);
		for (String field : List.of("contactName", "contactRole", "contactEmail", "contactPhone")) {
			assertThat(cleared.get(field).isNull()).as(field).isTrue();
		}
		assertThat(cleared.get("contactsRemoved").asBoolean()).isTrue();
		assertThat(cleared.get("company").asString()).as("every other field is kept").isEqualTo("Acme");
		assertThat(cleared.get("history").size()).isOne();
		assertThat(jdbc.queryForObject("select contact_removed_at from tracking_application where id = ?",
				Timestamp.class, UUID.fromString(old))).isEqualTo(Timestamp.from(NOW));
		assertThat(jdbc.queryForObject("select contact_email from tracking_application where id = ?", String.class,
				UUID.fromString(removed))).as("cleared when removed").isNull();
		assertThat(detail(recent).get("contactEmail").asString()).as("89 days").isEqualTo("meera@nuvento.com");
		assertThat(detail(changedSince).get("contactEmail").asString()).as("its latest change is 89 days old")
			.isEqualTo("jobs@zoho.com");
		assertThat(detail(recent).get("contactsRemoved").asBoolean()).isFalse();

		assertThat(retention.purge()).as("nothing left to clear").isZero();
	}

	@Test
	void aContactReEnteredByAnEditIsKept90DaysFromTheEdit() throws Exception {
		clock.set(NOW.minus(Duration.ofDays(91)));
		String id = add("Acme", "Java Developer", "Kochi", "APPLIED", "Anu", "hr@acme.in");
		clock.set(NOW);
		assertThat(retention.purge()).isOne();
		assertThat(detail(id).get("contactsRemoved").asBoolean()).isTrue();

		created(send("PUT", "/api/tracking/applications/" + id, "{\"company\": \"Acme\", \"title\":"
				+ " \"Java Developer\", \"contactName\": \"Ravi\", \"contactEmail\": \"ravi@acme.in\"}"), 200);
		clock.set(NOW.plus(Duration.ofDays(1)));
		assertThat(retention.purge()).as("its contact changed a day ago").isZero();
		created(send("PUT", "/api/tracking/applications/" + id, "{\"company\": \"Acme Corp\", \"title\":"
				+ " \"Java Developer\", \"contactName\": \"Ravi\", \"contactEmail\": \"ravi@acme.in\"}"), 200);
		clock.set(NOW.plus(Duration.ofDays(91)));

		assertThat(retention.purge()).as("an edit that leaves the contact as it was does not restart the clock")
			.isOne();
		assertThat(detail(id).get("contactEmail").isNull()).isTrue();
	}

	/** A posting first seen {@code age} before {@link #NOW}, with no location restrictions. */
	private UUID posting(String stage, String company, String title, String location, Duration age) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, normalized_company, normalized_title,
				    normalized_location, first_seen_at, stage, drop_reason)
				values (?, ?, ?, ?, ?, 'HYBRID', ?, '{}', 'PUBLISHED', 'Java.', ?, ?, ?, ?, ?, ?)""", id,
				"https://example.com/" + id, "https://apply.example.com/" + id, company, title, location,
				normalized(company).replaceAll(" (pvt ltd|pvt|ltd)$", ""), normalized(title), normalized(location),
				Timestamp.from(NOW.minus(age)), stage, "DROPPED".equals(stage) ? "USER_DISMISSED" : null);
		return id;
	}

	private static String normalized(String text) {
		return text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").strip();
	}

	private void contact(UUID postingId, String origin, String name, String email, String phone) {
		jdbc.update("""
				insert into contacts_contact (id, posting_id, origin, name, email, phone, created_at, updated_at)
				values (?, ?, ?, ?, ?, ?, ?, ?)""", UUID.randomUUID(), postingId, origin, name, email, phone,
				Timestamp.from(NOW.minusSeconds(600)), Timestamp.from(NOW.minusSeconds(600)));
	}

	/** Adds an application by hand and returns its id. */
	private String add(String company, String title, String location, String status, String contactName,
			String contactEmail) throws Exception {
		StringBuilder body = new StringBuilder("{\"company\": \"" + company + "\", \"title\": \"" + title
				+ "\", \"location\": \"" + location + "\", \"status\": \"" + status + "\"");
		if (contactName != null) {
			body.append(", \"contactName\": \"").append(contactName).append('"');
		}
		if (contactEmail != null) {
			body.append(", \"contactEmail\": \"").append(contactEmail).append('"');
		}
		return created(send("POST", "/api/tracking/applications", body.append('}').toString())).get("id").asString();
	}

	private JsonNode status(JsonNode application, String status) throws Exception {
		HttpResponse<String> response = send("PUT",
				"/api/tracking/applications/" + application.get("id").asString() + "/status",
				"{\"status\": \"" + status + "\"}");
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private JsonNode detail(JsonNode application) throws Exception {
		return detail(application.get("id").asString());
	}

	private JsonNode detail(String id) throws Exception {
		HttpResponse<String> response = send("GET", "/api/tracking/applications/" + id, null);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private JsonNode tracker(String query) throws Exception {
		HttpResponse<String> response = send("GET", "/api/tracking/applications?" + query, null);
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private JsonNode list(String path) throws Exception {
		HttpResponse<String> response = send("GET", path, null);
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body()).get("postings");
	}

	private JsonNode postingDetail(UUID postingId) throws Exception {
		HttpResponse<String> response = send("GET", "/api/inbox/postings/" + postingId, null);
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private static List<String> history(JsonNode application) {
		List<String> rows = new ArrayList<>();
		application.get("history")
			.forEach(row -> rows.add(row.get("status").asString() + " " + row.get("actor").asString() + " "
					+ row.get("changedAt").asString()));
		return rows;
	}

	private static List<String> strings(JsonNode items) {
		List<String> strings = new ArrayList<>();
		items.forEach(item -> strings.add(item.asString()));
		return strings;
	}

	private static List<String> ids(JsonNode items) {
		List<String> ids = new ArrayList<>();
		items.forEach(item -> ids.add(item.get("id").asString()));
		return ids;
	}

	private static JsonNode created(HttpResponse<String> response) throws Exception {
		return created(response, 201);
	}

	private static JsonNode created(HttpResponse<String> response, int status) throws Exception {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		return JSON.readTree(response.body());
	}

	private String stage(UUID postingId) {
		return jdbc.queryForObject("select stage from sourcing_posting where id = ?", String.class, postingId);
	}

	private Timestamp lastContactActivity(UUID postingId) {
		return jdbc.queryForObject("select last_activity_at from contacts_posting_state where posting_id = ?",
				Timestamp.class, postingId);
	}

	private static void assertProblem(HttpResponse<String> response, int status) throws Exception {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("application/problem+json"));
		assertThat(JSON.readTree(response.body()).get("status").asInt()).isEqualTo(status);
	}

	private HttpResponse<String> send(String method, String path, String body) throws IOException, InterruptedException {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
		if (body != null) {
			request.header("Content-Type", "application/json");
		}
		request.method(method,
				body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
		return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	private int count(String sql, Object... args) {
		Integer count = jdbc.queryForObject(sql, Integer.class, args);
		return count == null ? 0 : count;
	}

}

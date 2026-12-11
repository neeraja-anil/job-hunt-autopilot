package com.jobhunt.contacts;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
 * The user's contact endpoints and the contacts in the morning view (story 8), over HTTP against real Postgres: add,
 * edit, delete, "not found" and its undo, the 400 and 409 answers, and the inbox list and detail shapes.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, ContactsTestConfig.class })
class UserContactsIT {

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
		clock.set(ContactsTestConfig.NOW);
	}

	@Test
	void theUserAddsAContactWhichClearsNotFound() throws Exception {
		UUID posting = posting("CONTACTS_READY", null);
		assertThat(send("PUT", "/api/contacts/postings/" + posting + "/not-found", null).statusCode()).isEqualTo(204);
		assertThat(list().get(0).get("contactsNotFound").asBoolean()).isTrue();
		clock.set(ContactsTestConfig.NOW.plusSeconds(60));

		HttpResponse<String> added = send("POST", "/api/contacts/postings/" + posting + "/contacts", """
				{"name": " Anu ", "role": "TA Lead", "profileUrl": "https://www.linkedin.com/in/anu", "email": "",
				 "phone": null}""");

		assertThat(added.statusCode()).isEqualTo(201);
		JsonNode contact = JSON.readTree(added.body());
		assertThat(contact.get("origin").asString()).isEqualTo("USER");
		assertThat(contact.get("name").asString()).isEqualTo("Anu");
		assertThat(contact.get("role").asString()).isEqualTo("TA Lead");
		assertThat(contact.get("profileUrl").asString()).isEqualTo("https://www.linkedin.com/in/anu");
		assertThat(contact.get("email").isNull()).as("blank is absent").isTrue();
		assertThat(contact.get("postingId").asString()).isEqualTo(posting.toString());
		assertThat(state(posting)).containsEntry("not_found_at", null)
			.containsEntry("last_activity_at", Timestamp.from(ContactsTestConfig.NOW.plusSeconds(60)));

		JsonNode listed = list().get(0);
		assertThat(listed.get("contactCount").asInt()).isOne();
		assertThat(listed.get("contactsNotFound").asBoolean()).isFalse();
	}

	@Test
	void theUserEditsAndDeletesAPublishedContact() throws Exception {
		UUID posting = posting("CONTACTS_READY", null);
		UUID published = contact(posting, "PUBLISHED", "infopark", "hr@simelabs.com", null);
		UUID extracted = contact(posting, "EXTRACTED", null, null, "+919847012345");
		clock.set(ContactsTestConfig.NOW.plusSeconds(120));

		HttpResponse<String> edited = send("PUT", "/api/contacts/" + published,
				"{\"name\": \"Priya\", \"email\": \"Careers@Simelabs.com\", \"phone\": \"+91 484 487 4290\"}");

		assertThat(edited.statusCode()).isEqualTo(200);
		JsonNode contact = JSON.readTree(edited.body());
		assertThat(contact.get("origin").asString()).as("the origin is kept").isEqualTo("PUBLISHED");
		assertThat(contact.get("sourceName").asString()).isEqualTo("infopark");
		assertThat(contact.get("email").asString()).isEqualTo("careers@simelabs.com");
		assertThat(contact.get("phone").asString()).isEqualTo("+914844874290");
		assertThat(state(posting)).containsEntry("last_activity_at",
				Timestamp.from(ContactsTestConfig.NOW.plusSeconds(120)));

		clock.set(ContactsTestConfig.NOW.plusSeconds(180));
		assertThat(send("DELETE", "/api/contacts/" + extracted, null).statusCode()).isEqualTo(204);
		assertThat(count("select count(*) from contacts_contact where id = ?", extracted)).isZero();
		assertThat(state(posting)).containsEntry("last_activity_at",
				Timestamp.from(ContactsTestConfig.NOW.plusSeconds(180)));
		assertProblem(send("DELETE", "/api/contacts/" + extracted, null), 404);
		assertProblem(send("PUT", "/api/contacts/" + UUID.randomUUID(), "{\"name\": \"x\"}"), 404);
	}

	@Test
	void notFoundIsSetShownAndUndone() throws Exception {
		UUID posting = posting("SCORED", null);

		assertThat(send("PUT", "/api/contacts/postings/" + posting + "/not-found", null).statusCode()).isEqualTo(204);

		assertThat(list().get(0).get("contactsNotFound").asBoolean()).isTrue();
		assertThat(detail(posting).get("posting").get("contactsNotFound").asBoolean()).isTrue();
		assertThat(state(posting)).containsEntry("not_found_at", Timestamp.from(ContactsTestConfig.NOW))
			.containsEntry("last_activity_at", Timestamp.from(ContactsTestConfig.NOW));

		clock.set(ContactsTestConfig.NOW.plusSeconds(60));
		assertThat(send("DELETE", "/api/contacts/postings/" + posting + "/not-found", null).statusCode())
			.isEqualTo(204);
		assertThat(list().get(0).get("contactsNotFound").asBoolean()).isFalse();
		assertThat(state(posting)).as("an undo is not contact activity")
			.containsEntry("not_found_at", null)
			.containsEntry("last_activity_at", Timestamp.from(ContactsTestConfig.NOW));
	}

	@Test
	void notFoundIsRefusedWhileThePostingHasContacts() throws Exception {
		UUID posting = posting("CONTACTS_READY", null);
		contact(posting, "EXTRACTED", null, "hr@acme.in", null);

		assertProblem(send("PUT", "/api/contacts/postings/" + posting + "/not-found", null), 409);
		assertThat(count("select count(*) from contacts_posting_state")).isZero();
	}

	@Test
	void anEmailOrPhoneThePostingAlreadyHasIsRefusedWhateverItsOrigin() throws Exception {
		UUID posting = posting("CONTACTS_READY", null);
		UUID published = contact(posting, "PUBLISHED", "infopark", "hr@simelabs.com", null);
		contact(posting, "EXTRACTED", null, null, "+919847012345");
		String path = "/api/contacts/postings/" + posting + "/contacts";

		HttpResponse<String> email = send("POST", path, "{\"name\": \"Anu\", \"email\": \"HR@Simelabs.com\"}");
		assertProblem(email, 400);
		assertThat(JSON.readTree(email.body()).get("detail").asString())
			.isEqualTo("Email is already recorded for this posting.");
		assertProblem(send("POST", path, "{\"phone\": \"098470 12345\"}"), 400);
		UUID user = UUID.fromString(JSON.readTree(send("POST", path, "{\"email\": \"anu@simelabs.com\"}").body())
			.get("id")
			.asString());
		assertProblem(send("PUT", "/api/contacts/" + user, "{\"phone\": \"+91 98470 12345\"}"), 400);
		assertThat(send("PUT", "/api/contacts/" + published, "{\"name\": \"HR\", \"email\": \"hr@simelabs.com\"}")
			.statusCode()).as("a contact may keep its own value").isEqualTo(200);
		assertThat(count("select count(*) from contacts_contact")).isEqualTo(3);
	}

	@Test
	void aContactNeedsAFieldAValidEmailAnHttpsLinkAndAPhoneWithDigits() throws Exception {
		UUID posting = posting("CONTACTS_READY", null);
		String path = "/api/contacts/postings/" + posting + "/contacts";

		assertProblem(send("POST", path, "{}"), 400);
		assertProblem(send("POST", path, "{\"name\": \"  \", \"email\": \"\"}"), 400);
		assertProblem(send("POST", path, "{\"email\": \"anu@\"}"), 400);
		assertProblem(send("POST", path, "{\"name\": \"Anu\", \"profileUrl\": \"http://www.linkedin.com/in/anu\"}"), 400);
		assertProblem(send("POST", path, "{\"profileUrl\": \"javascript:alert(1)\"}"), 400);
		assertProblem(send("POST", path, "{\"phone\": \"n/a\"}"), 400);
		HttpResponse<String> notAPhone = send("POST", path, "{\"name\": \"Anu\", \"phone\": \"after 5pm\"}");
		assertProblem(notAPhone, 400);
		assertThat(JSON.readTree(notAPhone.body()).get("detail").asString()).isEqualTo("Phone must be an Indian mobile,"
				+ " an Indian landline with its STD code, or an international number starting with +.");
		assertProblem(send("POST", path, "{\"name\": \"" + "x".repeat(201) + "\"}"), 400);
		HttpResponse<String> problem = send("POST", path, "{\"email\": \"anu@\"}");
		assertThat(JSON.readTree(problem.body()).get("detail").asString()).isEqualTo("Email is not a valid address.");
		assertThat(count("select count(*) from contacts_contact")).isZero();

		UUID existing = contact(posting, "EXTRACTED", null, "hr@acme.in", null);
		assertProblem(send("PUT", "/api/contacts/" + existing, "{\"email\": \"not an email\"}"), 400);
		assertThat(jdbc.queryForObject("select email from contacts_contact where id = ?", String.class, existing))
			.isEqualTo("hr@acme.in");

		HttpResponse<String> phoneOnly = send("POST", path, "{\"phone\": \"+91 98470 12345\"}");
		assertThat(phoneOnly.statusCode()).isEqualTo(201);
		assertThat(JSON.readTree(phoneOnly.body()).get("phone").asString()).isEqualTo("+919847012345");
	}

	@Test
	void writesAreRefusedWith409OnAPostingThatIsNotQualifyingAnd404OnAMissingOne() throws Exception {
		UUID dropped = posting("DROPPED", "USER_DISMISSED");
		UUID contact = contact(dropped, "EXTRACTED", null, "hr@acme.in", null);
		UUID applied = posting("APPLIED", null);

		assertProblem(send("POST", "/api/contacts/postings/" + dropped + "/contacts", "{\"name\": \"Anu\"}"), 409);
		assertProblem(send("PUT", "/api/contacts/postings/" + dropped + "/not-found", null), 409);
		assertProblem(send("DELETE", "/api/contacts/postings/" + dropped + "/not-found", null), 409);
		assertProblem(send("PUT", "/api/contacts/" + contact, "{\"name\": \"Anu\"}"), 409);
		assertProblem(send("DELETE", "/api/contacts/" + contact, null), 409);
		assertProblem(send("POST", "/api/contacts/postings/" + applied + "/contacts", "{\"name\": \"Anu\"}"), 409);
		assertProblem(send("POST", "/api/contacts/postings/" + UUID.randomUUID() + "/contacts", "{\"name\": \"Anu\"}"),
				404);
		assertThat(count("select count(*) from contacts_contact")).as("nothing changed").isOne();
		assertThat(count("select count(*) from contacts_posting_state")).isZero();
	}

	@Test
	void aPreliminaryPostingShowsPeopleLinksAndAcceptsContacts() throws Exception {
		UUID prelim = posting("PRELIM_SCORED", null);

		JsonNode detail = detail(prelim);
		assertThat(links(detail)).hasSize(2);
		HttpResponse<String> added = send("POST", "/api/contacts/postings/" + prelim + "/contacts",
				"{\"email\": \"anu@simelabs.com\"}");
		assertThat(added.statusCode()).isEqualTo(201);
		assertThat(detail(prelim).get("posting").get("contactCount").asInt()).isOne();
	}

	@Test
	void theDetailShowsContactsInOrderWithTheirOriginAndThePeopleLinks() throws Exception {
		UUID posting = posting("CONTACTS_READY", null);
		contact(posting, "USER", null, "anu@simelabs.com", null);
		contact(posting, "EXTRACTED", null, null, "+919847012345");
		contact(posting, "PUBLISHED", "infopark", null, "04844874290");
		contact(posting, "PUBLISHED", "infopark", "hr@simelabs.com", null);

		JsonNode detail = detail(posting);

		List<String> contacts = new ArrayList<>();
		detail.get("contacts").forEach(contact -> contacts.add(contact.get("origin").asString() + " "
				+ text(contact, "sourceName") + " " + text(contact, "email") + " " + text(contact, "phone")));
		assertThat(contacts).containsExactly("PUBLISHED infopark hr@simelabs.com null",
				"PUBLISHED infopark null 04844874290", "EXTRACTED null null +919847012345",
				"USER null anu@simelabs.com null");
		JsonNode first = detail.get("contacts").get(0);
		assertThat(first.has("id")).isTrue();
		for (String field : List.of("name", "role", "profileUrl")) {
			assertThat(first.has(field)).as(field).isTrue();
			assertThat(first.get(field).isNull()).as(field).isTrue();
		}
		assertThat(detail.get("posting").get("contactCount").asInt()).isEqualTo(4);
		assertThat(detail.get("posting").get("contactsNotFound").asBoolean()).isFalse();
		assertThat(links(detail)).containsExactly(
				"Recruiters and HR https://www.linkedin.com/search/results/people/?keywords=%22Simelabs%22%20%28recruiter"
						+ "%20OR%20%22talent%20acquisition%22%20OR%20HR%29",
				"Hiring and engineering managers https://www.linkedin.com/search/results/people/?keywords=%22Simelabs%22"
						+ "%20%28%22engineering%20manager%22%20OR%20%22hiring%20manager%22%20OR%20%22tech%20lead%22%29");
		assertThat(detail.get("contactsRemoved").asBoolean()).isFalse();
		assertThat(list().get(0).get("contactCount").asInt()).isEqualTo(4);
	}

	@Test
	void theDetailSaysWhenRetentionRemovedTheContactDetails() throws Exception {
		UUID posting = posting("CONTACTS_READY", null);
		jdbc.update("insert into contacts_posting_state (posting_id, last_activity_at, purged_at) values (?, ?, ?)",
				posting, Timestamp.from(ContactsTestConfig.NOW.minus(Duration.ofDays(91))),
				Timestamp.from(ContactsTestConfig.NOW));

		assertThat(detail(posting).get("contactsRemoved").asBoolean()).isTrue();

		assertThat(send("POST", "/api/contacts/postings/" + posting + "/contacts", "{\"name\": \"Anu\"}").statusCode())
			.isEqualTo(201);
		assertThat(detail(posting).get("contactsRemoved").asBoolean()).as("new activity since").isFalse();
	}

	@Test
	void aDroppedPostingHasNoPeopleLinks() throws Exception {
		UUID dropped = posting("DROPPED", "BELOW_THRESHOLD");

		JsonNode detail = detail(dropped);

		assertThat(links(detail)).isEmpty();
		assertThat(detail.get("contacts").size()).isZero();
		assertThat(detail.get("posting").get("contactCount").asInt()).isZero();
	}

	/** A posting first seen an hour before {@link ContactsTestConfig#NOW}, with a full score so lists show it. */
	private UUID posting(String stage, String dropReason) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, normalized_company, normalized_title,
				    normalized_location, first_seen_at, stage, drop_reason)
				values (?, ?, ?, 'Simelabs', 'Java Developer', 'HYBRID', 'Kochi', '{}', 'PUBLISHED', 'Java.', 'simelabs',
				    'java developer', 'kochi', ?, ?, ?)""", id, "https://example.com/" + id, "https://example.com/" + id,
				Timestamp.from(ContactsTestConfig.NOW.minus(Duration.ofHours(1))), stage, dropReason);
		return id;
	}

	private UUID contact(UUID postingId, String origin, String sourceName, String email, String phone) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into contacts_contact (id, posting_id, origin, source_name, email, phone, created_at, updated_at)
				values (?, ?, ?, ?, ?, ?, ?, ?)""", id, postingId, origin, sourceName, email, phone,
				Timestamp.from(ContactsTestConfig.NOW), Timestamp.from(ContactsTestConfig.NOW));
		return id;
	}

	private Map<String, Object> state(UUID postingId) {
		return jdbc.queryForMap("select not_found_at, last_activity_at from contacts_posting_state where posting_id = ?",
				postingId);
	}

	private static List<String> links(JsonNode detail) {
		List<String> links = new ArrayList<>();
		detail.get("peopleSearchLinks")
			.forEach(link -> links.add(link.get("label").asString() + " " + link.get("url").asString()));
		return links;
	}

	private static String text(JsonNode node, String field) {
		return node.get(field).isNull() ? "null" : node.get(field).asString();
	}

	private JsonNode list() throws Exception {
		HttpResponse<String> response = send("GET", "/api/inbox/postings?view=today", null);
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body()).get("postings");
	}

	private JsonNode detail(UUID postingId) throws Exception {
		HttpResponse<String> response = send("GET", "/api/inbox/postings/" + postingId, null);
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body());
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

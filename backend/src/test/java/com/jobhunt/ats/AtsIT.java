package com.jobhunt.ats;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.contacts.ContactsTestConfig;
import com.jobhunt.platform.SettableClock;
import com.jobhunt.resumes.TestPdfs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The ATS match (story 18) and the ATS scanner (story 19) over HTTP: real Postgres, real resume PDFs uploaded through
 * the Resumes endpoint and read back with PDFBox, and the test profile's seeded vocabulary, titles and cities. Nothing
 * is written by a scan, and a pasted description reaches no row, file or log line, even with web request logging at
 * DEBUG.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "logging.level.org.springframework.web=DEBUG", "logging.level.com.jobhunt=DEBUG",
				"logging.level.org.apache.coyote=DEBUG" })
@Import({ TestcontainersConfiguration.class, ContactsTestConfig.class })
@ExtendWith(OutputCaptureExtension.class)
class AtsIT {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final Instant NOW = ContactsTestConfig.NOW;

	private static final Path STORE = temporaryStore();

	private final HttpClient client = HttpClient.newHttpClient();

	@LocalServerPort
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private SettableClock clock;

	@DynamicPropertySource
	static void store(DynamicPropertyRegistry registry) {
		registry.add("jobhunt.resumes.dir", STORE::toString);
	}

	@BeforeEach
	void startEmpty() {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, resumes_version, contacts_contact,"
				+ " contacts_posting_state, contacts_suppressed_value, scoring_score, sourcing_posting_contact,"
				+ " sourcing_posting_source, sourcing_posting");
		clock.set(NOW);
	}

	@Test
	void scansTheLatestResumeOrAPickedOneAndStoresNothing() throws Exception {
		UUID posting = posting("Backend role: Java, Apache Kafka and Redis on AWS.");
		String older = upload(TestPdfs.text("ASHA MENON", "SKILLS", "Java, Kafka, Redis, AWS"), "Full");
		clock.set(NOW.plusSeconds(60));
		String latest = upload(TestPdfs.text("ASHA MENON", "SKILLS", "Java, Redis"), "Short");
		int rows = rows();

		JsonNode match = json(get("/api/ats/postings/" + posting), 200);

		assertThat(match.get("state").asString()).isEqualTo("SCANNED");
		assertThat(match.get("resumeHash").asString()).isEqualTo(latest);
		// Java 3, Kafka 2, Redis 2, AWS 2 mentioned; Java and Redis found: 5 of 9.
		assertThat(match.get("score").asInt()).isEqualTo(56);
		assertThat(match.get("pass").asBoolean()).isFalse();
		assertThat(match.get("passMark").asInt()).isEqualTo(80);
		assertThat(match.get("keywords").toString()).isEqualTo("""
				[{"term":"Java","weight":3,"found":true},{"term":"Apache Kafka","weight":2,"found":false},\
				{"term":"AWS","weight":2,"found":false},{"term":"Redis","weight":2,"found":true}]""");
		assertThat(match.get("skillGaps").size()).as("every skill named is in the vocabulary").isZero();

		JsonNode picked = json(get("/api/ats/postings/" + posting + "?resume=" + older), 200);
		assertThat(picked.get("resumeHash").asString()).isEqualTo(older);
		assertThat(picked.get("score").asInt()).isEqualTo(100);
		assertThat(picked.get("pass").asBoolean()).isTrue();

		assertThat(rows()).as("a scan stores nothing").isEqualTo(rows);
	}

	@Test
	void anImageOnlyResumeHasNoTextAndAPostingWithoutDescriptionCannotBeScanned() throws Exception {
		UUID posting = posting("Java and Spring Boot.");
		UUID preliminary = posting(null);
		JsonNode noResume = json(get("/api/ats/postings/" + posting), 200);
		assertThat(noResume.get("state").asString()).isEqualTo("NO_RESUME");
		assertThat(noResume.get("resumeHash").isNull()).isTrue();
		assertThat(noResume.get("score").isNull()).isTrue();

		String scan = upload(TestPdfs.imageOnly(), "Scan");

		JsonNode match = json(get("/api/ats/postings/" + posting), 200);
		assertThat(match.get("state").asString()).isEqualTo("NO_RESUME_TEXT");
		assertThat(match.get("resumeHash").asString()).isEqualTo(scan);
		assertThat(match.get("keywords").size()).isZero();
		assertThat(json(get("/api/ats/postings/" + preliminary), 200).get("state").asString())
			.isEqualTo("NO_DESCRIPTION");
	}

	@Test
	void anUnknownPostingOrResumeIsNotFound() throws Exception {
		UUID posting = posting("Java");
		upload(TestPdfs.text("Java"), "Java");

		assertProblem(get("/api/ats/postings/" + UUID.randomUUID()), 404, "No posting");
		assertProblem(get("/api/ats/postings/" + posting + "?resume=" + "e".repeat(64)), 404, "No resume version");
		assertProblem(get("/api/ats/postings/" + posting + "?resume=nope"), 404, "No resume version");
	}

	@Test
	void aResumeWhoseStoredFileIsGoneFailsWithoutShowingTheStorePath() throws Exception {
		UUID posting = posting("Java and Kafka.");
		String hash = upload(TestPdfs.text("Java"), "Backend v1");
		Files.delete(STORE.resolve(hash + ".pdf"));

		HttpResponse<String> response = get("/api/ats/postings/" + posting);

		assertProblem(response, 500, "The stored file of resume version “Backend v1” cannot be read.");
		assertThat(response.body()).doesNotContain(STORE.toString()).doesNotContain(hash + ".pdf");
	}

	@Test
	void scansAPastedDescriptionWithFormatChecksAndAVerdict() throws Exception {
		String hash = upload(wellFormedResume("Java, Apache Kafka, Redis, AWS"), "Full");

		JsonNode scan = json(scan("{\"description\":\"Backend role: Java, Kafka and Redis on AWS.\"}"), 200);

		assertThat(scan.get("state").asString()).isEqualTo("SCANNED");
		assertThat(scan.get("resumeHash").asString()).isEqualTo(hash);
		assertThat(scan.get("score").asInt()).isEqualTo(100);
		assertThat(scan.get("pass").asBoolean()).isTrue();
		assertThat(scan.get("checks").toString()).isEqualTo("""
				[{"check":"HEADINGS","label":"Standard section headings extract (any common wording)","pass":true,"missing":[]},\
				{"check":"TITLE_IN_HEADER","label":"A target title appears in the header","pass":true,"missing":[]},\
				{"check":"EMAIL","label":"Email present","pass":true,"missing":[]},\
				{"check":"PHONE","label":"Phone present","pass":true,"missing":[]},\
				{"check":"CITY_IN_HEADER","label":"A target city appears in the header","pass":true,"missing":[]}]""");
		assertThat(scan.get("verdict").asString()).isEqualTo("PASS");
	}

	@Test
	void theScannerAcceptsCommonHeadingsAndNamesTheMissingOnes() throws Exception {
		upload(TestPdfs.text("ASHA MENON", "Java Developer", "Kochi, Kerala | asha.menon@example.com | +91 98765 43210",
				"Professional Summary", "Three years building backend services.", "Experience", "Acme, 2022 to now",
				"Technical Skills", "Java"), "No education");

		JsonNode headings = json(scan("{\"description\":\"Java\"}"), 200).get("checks").get(0);

		assertThat(headings.toString()).isEqualTo("""
				{"check":"HEADINGS","label":"Standard section headings extract (any common wording)","pass":false,\
				"missing":["Education"]}""");
	}

	@Test
	void theScannerPicksAVersionAndGivesStatesWithoutAScore() throws Exception {
		assertThat(json(scan("{\"description\":\"Java\"}"), 200).get("state").asString()).isEqualTo("NO_RESUME");
		String older = upload(TestPdfs.text("ASHA MENON", "Java Developer", "Kochi | asha.menon@example.com", "SUMMARY",
				"SKILLS", "Java", "PROFESSIONAL EXPERIENCE", "EDUCATION"), "No phone");
		clock.set(NOW.plusSeconds(60));
		String image = upload(TestPdfs.imageOnly(), "Scan");

		JsonNode latest = json(scan("{\"description\":\"Java and Kafka\"}"), 200);
		assertThat(latest.get("state").asString()).isEqualTo("NO_RESUME_TEXT");
		assertThat(latest.get("resumeHash").asString()).isEqualTo(image);
		assertThat(latest.get("checks").size()).isZero();
		assertThat(latest.get("verdict").isNull()).isTrue();

		JsonNode picked = json(scan("{\"description\":\"Java\",\"resume\":\"" + older + "\"}"), 200);
		assertThat(picked.get("resumeHash").asString()).isEqualTo(older);
		assertThat(picked.get("score").asInt()).isEqualTo(100);
		assertThat(picked.get("verdict").asString()).as("no phone").isEqualTo("NEEDS_WORK");

		JsonNode noKeywords = json(scan("{\"description\":\"A pastry chef.\",\"resume\":\"" + older + "\"}"),
				200);
		assertThat(noKeywords.get("state").asString()).isEqualTo("NO_KNOWN_KEYWORDS");
		assertThat(noKeywords.get("checks").size()).isEqualTo(5);
		assertThat(noKeywords.get("score").isNull()).isTrue();
		assertThat(noKeywords.get("verdict").isNull()).isTrue();
	}

	@Test
	void thePastedDescriptionIsNeverStoredOrLogged(CapturedOutput output) throws Exception {
		String marker = "PASTEDJD" + UUID.randomUUID().toString().replace("-", "");
		upload(wellFormedResume("Java"), "Full");
		Set<Path> files = storeFiles();
		int rows = rows();

		json(scan("{\"description\":\"Java and Kafka. " + marker + "\"}"), 200);
		json(scan("{\"description\":\"" + marker + " pastry\"}"), 200);
		assertProblem(scan("{\"description\":\"   \"}"), 400, "Paste a job description to scan.");
		assertProblem(scan("{\"description\":\"" + marker + "x".repeat(50_001) + "\"}"), 400,
				"longer than 50,000 characters");
		assertProblem(scan("{\"description\":\"Java " + marker + "\",\"resume\":\"" + "e".repeat(64) + "\"}"),
				404, "No resume version");
		HttpResponse<String> badHash = scan("{\"description\":\"Java\",\"resume\":\"" + marker + "\"}");
		assertProblem(badHash, 400, "The resume version must be a SHA-256 in lower-case hex.");
		assertThat(badHash.body()).doesNotContain(marker);
		assertProblem(scan("{\"description\": " + marker + " Java}"), 400, "The request is not valid JSON");
		assertProblem(scan("[\"" + marker + "\"]"), 400, "The request is not valid JSON");

		assertThat(rows()).as("a scan stores nothing").isEqualTo(rows);
		assertThat(rowsHolding(marker)).as("no row holds the pasted text").isZero();
		assertThat(storeFiles()).as("no file is written").isEqualTo(files);
		assertThat(output.getAll()).as("requests were logged at DEBUG").contains("/api/ats/scan");
		assertThat(output.getAll()).as("no log line holds the pasted text").doesNotContain(marker);
	}

	@Test
	void theScannerRefusesABlankOrTooLongDescription() throws Exception {
		upload(wellFormedResume("Java"), "Full");

		assertProblem(scan("{\"description\":\"\"}"), 400, "Paste a job description to scan.");
		assertProblem(scan("{}"), 400, "Paste a job description to scan.");
		assertProblem(scan("null"), 400, "Paste a job description to scan.");
		assertProblem(scan(""), 400, "The request is not valid JSON");
		assertProblem(scan("{\"description\":\"" + "x".repeat(50_001) + "\"}"), 400,
				"The description is longer than 50,000 characters; shorten it to scan.");
		assertThat(json(scan("{\"description\":\"Java " + "x".repeat(49_995) + "\"}"), 200).get("state").asString())
			.isEqualTo("SCANNED");
	}

	@Test
	void theScannerTakesOnlyJson() throws Exception {
		upload(wellFormedResume("Java"), "Full");

		HttpResponse<String> response = client.send(
				HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/ats/scan"))
					.header("Content-Type", "text/plain")
					.POST(HttpRequest.BodyPublishers.ofString("{\"description\":\"Java\"}"))
					.build(),
				HttpResponse.BodyHandlers.ofString());

		assertThat(response.statusCode()).as(response.body()).isEqualTo(415);
	}

	@Test
	void skillsOutsideTheVocabularyAreListedOnThePostingAndTheScannerAlike() throws Exception {
		String description = "Java services on Terraform and Golang; Terraform modules; Docker.";
		UUID posting = posting(description);
		upload(wellFormedResume("Java, Docker"), "Full");

		JsonNode match = json(get("/api/ats/postings/" + posting), 200);
		JsonNode scan = json(scan("{\"description\":\"" + description + "\"}"), 200);

		assertThat(match.get("state").asString()).isEqualTo("SCANNED");
		assertThat(match.get("score").asInt()).as("Java and Docker found; the gaps leave the score alone").isEqualTo(100);
		assertThat(match.get("keywords").toString()).doesNotContain("Terraform").doesNotContain("Golang");
		assertThat(match.get("skillGaps").toString()).isEqualTo("[\"Terraform\",\"Golang\"]");
		assertThat(scan.get("skillGaps")).isEqualTo(match.get("skillGaps"));
		assertThat(scan.get("score").asInt()).isEqualTo(100);
	}

	@Test
	void skillGapsAreGivenWithNoKnownKeywordsAndNotWithoutADescription() throws Exception {
		UUID posting = posting("Golang and Rust on Terraform. Rust first.");
		UUID preliminary = posting(null);
		upload(wellFormedResume("Java"), "Full");

		JsonNode match = json(get("/api/ats/postings/" + posting), 200);
		assertThat(match.get("state").asString()).isEqualTo("NO_KNOWN_KEYWORDS");
		assertThat(match.get("score").isNull()).isTrue();
		assertThat(match.get("skillGaps").toString()).isEqualTo("[\"Rust\",\"Golang\",\"Terraform\"]");
		assertThat(match.get("tailoring").toString()).as("no test fact mentions them; nothing matched to lead with")
			.isEqualTo("""
					{"add":[],"gaps":[{"term":"Rust","source":"SKILL"},{"term":"Golang","source":"SKILL"},\
					{"term":"Terraform","source":"SKILL"}],"leadWith":[]}""");

		JsonNode scan = json(scan("{\"description\":\"Golang and Rust on Terraform. Rust first.\"}"), 200);
		assertThat(scan.get("state").asString()).isEqualTo("NO_KNOWN_KEYWORDS");
		assertThat(scan.get("skillGaps")).isEqualTo(match.get("skillGaps"));

		assertThat(json(get("/api/ats/postings/" + preliminary), 200).get("skillGaps").size()).isZero();
	}

	@Test
	void tailoringIsSuggestedFromTheProfilesFactsOnThePostingAndTheScannerAlike() throws Exception {
		String description = "Java and Apache Kafka services on Terraform.";
		UUID posting = posting(description);
		UUID preliminary = posting(null);
		upload(wellFormedResume("Java"), "Full");

		JsonNode match = json(get("/api/ats/postings/" + posting), 200);
		JsonNode scan = json(scan("{\"description\":\"" + description + "\"}"), 200);

		assertThat(match.get("score").asInt()).as("Java 3 found, Kafka 2 missing, as without tailoring").isEqualTo(60);
		assertThat(match.get("skillGaps").toString()).isEqualTo("[\"Terraform\"]");
		assertThat(match.get("tailoring").toString()).isEqualTo("""
				{"add":[{"term":"Apache Kafka","source":"KEYWORD","factId":"messaging",\
				"factText":"Apache Kafka and MQTT messaging.","matched":"Apache Kafka","where":"SKILLS"}],\
				"gaps":[{"term":"Terraform","source":"SKILL"}],"leadWith":["Java"]}""");
		assertThat(scan.get("tailoring")).isEqualTo(match.get("tailoring"));
		assertThat(json(get("/api/ats/postings/" + preliminary), 200).get("tailoring").toString())
			.isEqualTo("{\"add\":[],\"gaps\":[],\"leadWith\":[]}");
	}

	/** A resume that passes all five format checks for the test profile, with these skills. */
	private static byte[] wellFormedResume(String skills) {
		return TestPdfs.text("ASHA MENON", "Java Developer", "Kochi, Kerala | asha.menon@example.com | +91 98765 43210",
				"SUMMARY", "Three years building backend services.", "SKILLS", skills, "PROFESSIONAL EXPERIENCE",
				"Acme, 2022 to now", "EDUCATION", "B.Tech");
	}

	private HttpResponse<String> scan(String body) throws IOException, InterruptedException {
		return client.send(
				HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/ats/scan"))
					.header("Content-Type", "application/json")
					.POST(HttpRequest.BodyPublishers.ofString(body))
					.build(),
				HttpResponse.BodyHandlers.ofString());
	}

	/** Rows in any table of the schema whose text form contains {@code text}. */
	private int rowsHolding(String text) {
		int total = 0;
		for (String table : jdbc.queryForList("select table_name from information_schema.tables"
				+ " where table_schema = current_schema() and table_type = 'BASE TABLE'", String.class)) {
			Integer count = jdbc.queryForObject(
					"select count(*) from \"" + table + "\" t where strpos(t::text, ?) > 0", Integer.class, text);
			total += count == null ? 0 : count;
		}
		return total;
	}

	private static Set<Path> storeFiles() throws IOException {
		try (Stream<Path> files = Files.walk(STORE.getParent())) {
			return files.collect(Collectors.toSet());
		}
	}

	private int rows() {
		Integer count = jdbc.queryForObject("select (select count(*) from resumes_version)"
				+ " + (select count(*) from sourcing_posting) + (select count(*) from scoring_score)", Integer.class);
		return count == null ? 0 : count;
	}

	private UUID posting(String description) {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, normalized_company, normalized_title,
				    normalized_location, first_seen_at, stage)
				values (?, ?, ?, 'Simelabs', 'Java Developer', 'HYBRID', 'Kochi', '{}', 'PUBLISHED', ?,
				    'simelabs', 'java developer', 'kochi', ?, ?)""", id, "https://example.com/" + id,
				"https://apply.example.com/" + id, description, Timestamp.from(NOW.minus(Duration.ofHours(1))),
				description == null ? "PRELIM_SCORED" : "SCORED");
		return id;
	}

	/** Uploads through the Resumes endpoint, as the user does. */
	private String upload(byte[] pdf, String label) throws Exception {
		String boundary = "----ats-it-" + UUID.randomUUID();
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"resume.pdf\"\r\n"
				+ "Content-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.UTF_8));
		body.write(pdf);
		body.write(("\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"label\"\r\n\r\n" + label
				+ "\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
		HttpResponse<String> response = client.send(
				HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/resumes"))
					.header("Content-Type", "multipart/form-data; boundary=" + boundary)
					.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
					.build(),
				HttpResponse.BodyHandlers.ofString());
		return json(response, 201).get("hash").asString();
	}

	private HttpResponse<String> get(String path) throws IOException, InterruptedException {
		return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
				HttpResponse.BodyHandlers.ofString());
	}

	private static JsonNode json(HttpResponse<String> response, int status) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		return JSON.readTree(response.body());
	}

	private static void assertProblem(HttpResponse<String> response, int status, String detail) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		assertThat(response.headers().firstValue("Content-Type"))
			.hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
		assertThat(JSON.readTree(response.body()).get("detail").asString()).contains(detail);
	}

	private static Path temporaryStore() {
		try {
			return Files.createDirectories(Files.createTempDirectory("ats-it-").resolve("store"));
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}

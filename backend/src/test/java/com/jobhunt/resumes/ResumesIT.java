package com.jobhunt.resumes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;

import com.jobhunt.TestcontainersConfiguration;
import com.jobhunt.contacts.ContactsTestConfig;
import com.jobhunt.platform.SettableClock;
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
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Resume versions (story 10), over HTTP against real Postgres and a temporary store directory: upload, the
 * byte-identical re-upload, the 400s for what is not a PDF or too large, opening a version byte for byte, a tampered,
 * missing or badly named file, the newest-first list, the resume on Mark as applied, manual add and edit, and the
 * database refusing to update or delete a version.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, ContactsTestConfig.class })
@ExtendWith(OutputCaptureExtension.class)
class ResumesIT {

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
	void startEmpty() throws IOException {
		jdbc.execute("truncate pipeline_run cascade");
		jdbc.execute("truncate tracking_status_history, tracking_application, drafting_draft, drafting_referral_draft,"
				+ " contacts_referral_candidate, resumes_version, contacts_contact,"
				+ " contacts_posting_state, contacts_suppressed_value, scoring_score, sourcing_posting_contact,"
				+ " sourcing_posting_source, sourcing_posting");
		try (Stream<Path> files = Files.walk(STORE)) {
			for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
				if (!file.equals(STORE)) {
					Files.delete(file);
				}
			}
		}
		clock.set(NOW);
	}

	@Test
	void anUploadIsStoredOnceUnderItsHashReadOnlyWithItsRow() throws Exception {
		byte[] pdf = pdf(200 * 1024, 1);

		JsonNode version = json(upload("resume.pdf", pdf, "Java v3"), 201);

		String hash = sha256(pdf);
		assertThat(version.get("hash").asString()).isEqualTo(hash);
		assertThat(version.get("label").asString()).isEqualTo("Java v3");
		assertThat(version.get("fileName").asString()).isEqualTo("resume.pdf");
		assertThat(version.get("sizeBytes").asLong()).isEqualTo(pdf.length);
		assertThat(version.get("uploadedAt").asString()).as("in IST").isEqualTo("2026-11-04T08:30:00+05:30");
		Path file = STORE.resolve(hash + ".pdf");
		assertThat(file).exists().hasBinaryContent(pdf);
		assertThat(Files.getPosixFilePermissions(file)).as("read-only")
			.doesNotContain(PosixFilePermission.OWNER_WRITE, PosixFilePermission.GROUP_WRITE,
					PosixFilePermission.OTHERS_WRITE);
		assertThat(storedFiles()).as("no temporary file is left").containsExactly(hash + ".pdf");
		assertThat(jdbc.queryForMap("select label, original_name, size_bytes, uploaded_at from resumes_version"
				+ " where hash = ?", hash)).containsEntry("label", "Java v3")
			.containsEntry("original_name", "resume.pdf")
			.containsEntry("size_bytes", (long) pdf.length)
			.containsEntry("uploaded_at", Timestamp.from(NOW));
	}

	@Test
	void aByteIdenticalReUploadReturnsTheExistingVersionUnchangedWith200() throws Exception {
		byte[] pdf = pdf(200 * 1024, 1);
		JsonNode first = json(upload("resume.pdf", pdf, "Java v3"), 201);
		clock.set(NOW.plus(Duration.ofHours(2)));

		JsonNode again = json(upload("copy.pdf", pdf, "again"), 200);

		assertThat(again).isEqualTo(first);
		assertThat(again.get("label").asString()).isEqualTo("Java v3");
		assertThat(count("select count(*) from resumes_version")).isOne();
		assertThat(storedFiles()).containsExactly(first.get("hash").asString() + ".pdf");
	}

	@Test
	void aReUploadRestoresAMissingFileWithTheSameBytes() throws Exception {
		byte[] pdf = pdf(1024, 2);
		String hash = json(upload("resume.pdf", pdf, null), 201).get("hash").asString();
		Files.delete(STORE.resolve(hash + ".pdf"));

		json(upload("resume.pdf", pdf, null), 200);

		HttpResponse<byte[]> opened = open(hash);
		assertThat(opened.statusCode()).isEqualTo(200);
		assertThat(opened.body()).isEqualTo(pdf);
	}

	@Test
	void whatIsNotAPdfIsRefusedWith400AndNothingIsStored() throws Exception {
		byte[] docx = { 'P', 'K', 3, 4, 20, 0, 6, 0 };

		assertProblem(upload("cv.docx", docx, null), 400, "PDF");
		assertProblem(upload("cv.pdf", "Dear hiring manager".getBytes(StandardCharsets.UTF_8), null), 400, "PDF");
		assertProblem(upload("cv.pdf", "%PDF".getBytes(StandardCharsets.US_ASCII), null), 400, "PDF");
		assertProblem(upload("cv.pdf", new byte[0], null), 400, "empty");
		assertProblem(send(multipart(List.of(new Part("label", null, "x".getBytes(StandardCharsets.UTF_8))))), 400,
				null);
		assertThat(count("select count(*) from resumes_version")).isZero();
		assertThat(storedFiles()).isEmpty();
	}

	@Test
	void aFileOver10MbIsRefusedWith400() throws Exception {
		assertProblem(upload("big.pdf", pdf(11 * 1024 * 1024, 3), null), 400, "10 MB");
		assertThat(count("select count(*) from resumes_version")).isZero();
		assertThat(storedFiles()).isEmpty();
	}

	@Test
	void theLabelDefaultsToTheFileNameAndIsAtMost100Characters() throws Exception {
		assertThat(json(upload("Java Resume.PDF", pdf(1024, 4), "  "), 201).get("label").asString())
			.isEqualTo("Java Resume");
		assertThat(json(upload("dir/sub/Cv 2026.pdf", pdf(1024, 5), null), 201).get("fileName").asString())
			.as("no directory part").isEqualTo("Cv 2026.pdf");
		assertProblem(upload("resume.pdf", pdf(1024, 6), "x".repeat(101)), 400, "100");
		assertThat(json(upload("resume.pdf", pdf(1024, 6), "x".repeat(100)), 201).get("label").asString())
			.hasSize(100);
	}

	@Test
	void openingAVersionReturnsTheSameBytesInlineAsPdf() throws Exception {
		byte[] pdf = pdf(200 * 1024, 7);
		String hash = json(upload("../../Java v3.pdf", pdf, "Java v3"), 201).get("hash").asString();

		HttpResponse<byte[]> opened = open(hash);

		assertThat(opened.statusCode()).isEqualTo(200);
		assertThat(opened.body()).isEqualTo(pdf);
		assertThat(opened.headers().firstValue("Content-Type")).hasValue("application/pdf");
		assertThat(opened.headers().firstValue("Content-Disposition")).hasValue("inline; filename=\"Java v3.pdf\"");
		assertThat(opened.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
	}

	@Test
	void aNonAsciiFileNameOpensWithAnEncodedFileName() throws Exception {
		String hash = json(upload("Résumé.pdf", pdf(1024, 19), null), 201).get("hash").asString();

		HttpResponse<byte[]> opened = open(hash);

		assertThat(opened.statusCode()).isEqualTo(200);
		assertThat(opened.headers().firstValue("Content-Disposition")).hasValueSatisfying(
				value -> assertThat(value).startsWith("inline;").contains("filename*=UTF-8''R%C3%A9sum%C3%A9.pdf"));
	}

	@Test
	void aSymlinkAtAVersionsNameIsRefusedOnUploadAndOpen(CapturedOutput output) throws Exception {
		byte[] pdf = pdf(2048, 20);
		String hash = sha256(pdf);
		Path outside = Files.write(STORE.getParent().resolve("planted.pdf"), pdf);
		Path link = Files.createSymbolicLink(STORE.resolve(hash + ".pdf"), outside);
		try {
			assertProblem(upload("resume.pdf", pdf, "Java v3"), 500, "not a regular file");
			assertThat(count("select count(*) from resumes_version")).as("nothing stored").isZero();

			Files.delete(link);
			json(upload("resume.pdf", pdf, "Java v3"), 201);
			Files.delete(STORE.resolve(hash + ".pdf"));
			Files.createSymbolicLink(STORE.resolve(hash + ".pdf"), outside);

			HttpResponse<byte[]> opened = open(hash);
			assertThat(opened.statusCode()).as("the link is not followed").isEqualTo(500);
			assertThat(new String(opened.body(), StandardCharsets.UTF_8)).doesNotContain("%PDF");
			assertThat(output).contains("is not a regular file");
			assertThat(Files.isSymbolicLink(STORE.resolve(hash + ".pdf"))).as("left as it is").isTrue();
		}
		finally {
			Files.delete(outside);
		}
	}

	@Test
	void theListIsNewestFirstWithLabelFileNameSizeAndIstTime() throws Exception {
		json(upload("old.pdf", pdf(1000, 8), "Old"), 201);
		clock.set(NOW.plus(Duration.ofDays(1)));
		json(upload("new.pdf", pdf(2000, 9), "New"), 201);

		HttpResponse<String> listed = get("/api/resumes");

		JsonNode versions = json(listed, 200).get("versions");
		assertThat(versions).hasSize(2);
		assertThat(versions.get(0).get("label").asString()).isEqualTo("New");
		assertThat(versions.get(0).get("fileName").asString()).isEqualTo("new.pdf");
		assertThat(versions.get(0).get("sizeBytes").asLong()).isEqualTo(2000);
		assertThat(versions.get(0).get("uploadedAt").asString()).isEqualTo("2026-11-05T08:30:00+05:30");
		assertThat(versions.get(1).get("label").asString()).isEqualTo("Old");
	}

	@Test
	void aTamperedFileIsRefusedWith500AndLogged(CapturedOutput output) throws Exception {
		byte[] pdf = pdf(4096, 10);
		String hash = json(upload("resume.pdf", pdf, "Java v3"), 201).get("hash").asString();
		Path file = STORE.resolve(hash + ".pdf");
		Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
		byte[] tampered = pdf.clone();
		tampered[tampered.length - 1] ^= 1;
		Files.write(file, tampered);

		HttpResponse<byte[]> opened = open(hash);

		assertThat(opened.statusCode()).isEqualTo(500);
		assertThat(opened.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("application/problem+json"));
		assertThat(new String(opened.body(), StandardCharsets.UTF_8)).contains("no longer matches its hash")
			.doesNotContain("%PDF");
		assertThat(output).contains("Resume version " + hash).contains("no longer matches its hash");
		assertProblem(upload("resume.pdf", pdf, null), 500, "no longer matches");
		assertThat(file).as("never replaced").hasBinaryContent(tampered);
	}

	@Test
	void aMissingFileIsRefusedWith404AndLogged(CapturedOutput output) throws Exception {
		String hash = json(upload("resume.pdf", pdf(4096, 11), "Java v3"), 201).get("hash").asString();
		Files.delete(STORE.resolve(hash + ".pdf"));

		HttpResponse<byte[]> opened = open(hash);

		assertThat(opened.statusCode()).isEqualTo(404);
		assertThat(new String(opened.body(), StandardCharsets.UTF_8)).contains("missing");
		assertThat(output).contains("Resume version " + hash).contains("is missing");
	}

	@Test
	void anUnknownOrBadlyFormedHashIsRefusedWithoutTouchingTheFileSystem() throws Exception {
		Files.writeString(STORE.getParent().resolve("outside.pdf"), "%PDF-secret");
		try {
			assertProblem(get("/api/resumes/" + "a".repeat(64)), 404, "No resume version");
			assertProblem(get("/api/resumes/" + "A".repeat(64)), 400, "64 lowercase hex");
			assertProblem(get("/api/resumes/not-a-hash"), 400, "64 lowercase hex");
			assertProblem(get("/api/resumes/" + "a".repeat(63)), 400, "64 lowercase hex");
			for (String path : List.of("/api/resumes/../../etc/passwd", "/api/resumes/..%2F..%2Fetc%2Fpasswd",
					"/api/resumes/..%2Foutside", "/api/resumes/%2e%2e%2foutside.pdf")) {
				HttpResponse<String> response = get(path);
				assertThat(response.statusCode()).as(path).isIn(400, 404);
				assertThat(response.body()).as(path).doesNotContain("root:").doesNotContain("secret");
			}
		}
		finally {
			Files.delete(STORE.getParent().resolve("outside.pdf"));
		}
	}

	@Test
	void markAsAppliedRecordsTheLatestVersionAndTheDetailShowsIt() throws Exception {
		json(upload("old.pdf", pdf(1000, 12), "Old"), 201);
		clock.set(NOW.plus(Duration.ofHours(1)));
		String latest = json(upload("new.pdf", pdf(1000, 13), "Java v3"), 201).get("hash").asString();
		UUID posting = posting();

		JsonNode application = json(send("POST", "/api/tracking/postings/" + posting + "/applications", null), 201);

		assertThat(application.get("resumeHash").asString()).isEqualTo(latest);
		assertThat(application.get("resume").get("hash").asString()).isEqualTo(latest);
		assertThat(application.get("resume").get("label").asString()).isEqualTo("Java v3");
		assertThat(application.get("resume").get("uploadedAt").asString()).isEqualTo("2026-11-04T09:30:00+05:30");
		assertThat(jdbc.queryForObject("select resume_hash from tracking_application", String.class))
			.isEqualTo(latest);
	}

	@Test
	void markAsAppliedWithNoVersionRecordsNone() throws Exception {
		JsonNode application = json(send("POST", "/api/tracking/postings/" + posting() + "/applications", null), 201);

		assertThat(application.get("resumeHash").isNull()).isTrue();
		assertThat(application.has("resume")).as("absent when none").isFalse();
	}

	@Test
	void anOlderVersionChosenOnEditIsSavedAndOpensTheOlderFile() throws Exception {
		byte[] older = pdf(3000, 14);
		String olderHash = json(upload("old.pdf", older, "Old"), 201).get("hash").asString();
		clock.set(NOW.plus(Duration.ofHours(1)));
		json(upload("new.pdf", pdf(3000, 15), "New"), 201);
		JsonNode application = json(send("POST", "/api/tracking/postings/" + posting() + "/applications", null), 201);
		String id = application.get("id").asString();

		JsonNode edited = json(send("PUT", "/api/tracking/applications/" + id,
				"{\"company\": \"Simelabs\", \"title\": \"Java Developer\", \"resumeHash\": \"" + olderHash + "\"}"),
				200);

		assertThat(edited.get("resume").get("label").asString()).isEqualTo("Old");
		JsonNode detail = json(get("/api/tracking/applications/" + id), 200);
		assertThat(detail.get("resumeHash").asString()).isEqualTo(olderHash);
		HttpResponse<byte[]> opened = open(detail.get("resume").get("hash").asString());
		assertThat(opened.statusCode()).isEqualTo(200);
		assertThat(opened.body()).isEqualTo(older);

		JsonNode kept = json(send("PUT", "/api/tracking/applications/" + id,
				"{\"company\": \"Simelabs\", \"title\": \"Java Developer\", \"location\": \"Kochi\"}"), 200);
		assertThat(kept.get("location").asString()).isEqualTo("Kochi");
		assertThat(kept.get("resumeHash").asString()).as("absent keeps the current one").isEqualTo(olderHash);

		JsonNode cleared = json(send("PUT", "/api/tracking/applications/" + id,
				"{\"company\": \"Simelabs\", \"title\": \"Java Developer\", \"resumeHash\": null}"), 200);
		assertThat(cleared.get("resumeHash").isNull()).as("none chosen").isTrue();
		assertThat(cleared.has("resume")).isFalse();
	}

	@Test
	void aManualApplicationTakesAChosenVersionOrNone() throws Exception {
		String hash = json(upload("resume.pdf", pdf(1000, 16), "Java v3"), 201).get("hash").asString();

		JsonNode with = json(send("POST", "/api/tracking/applications",
				"{\"company\": \"Acme\", \"title\": \"Java Dev\", \"status\": \"APPLIED\", \"resumeHash\": \"" + hash
						+ "\"}"),
				201);
		JsonNode without = json(send("POST", "/api/tracking/applications",
				"{\"company\": \"Acme\", \"title\": \"Java Dev\", \"status\": \"APPLIED\", \"resumeHash\": \"\"}"), 201);

		assertThat(with.get("resume").get("label").asString()).isEqualTo("Java v3");
		assertThat(without.get("resumeHash").isNull()).isTrue();
	}

	@Test
	void anUnknownResumeHashIsRefusedWith400() throws Exception {
		json(upload("resume.pdf", pdf(1000, 17), "Java v3"), 201);
		JsonNode application = json(send("POST", "/api/tracking/postings/" + posting() + "/applications", null), 201);
		String id = application.get("id").asString();
		String random = sha256(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));

		for (String hash : List.of(random, "not-a-hash", random.toUpperCase(Locale.ROOT))) {
			assertProblem(send("PUT", "/api/tracking/applications/" + id,
					"{\"company\": \"Simelabs\", \"title\": \"Java Developer\", \"resumeHash\": \"" + hash + "\"}"),
					400, "resume version");
			assertProblem(send("POST", "/api/tracking/applications",
					"{\"company\": \"Acme\", \"title\": \"Java Dev\", \"status\": \"APPLIED\", \"resumeHash\": \""
							+ hash + "\"}"),
					400, "resume version");
		}
		assertThat(json(get("/api/tracking/applications/" + id), 200).get("resumeHash").asString())
			.isEqualTo(application.get("resumeHash").asString());
		assertThat(count("select count(*) from tracking_application")).isOne();
	}

	@Test
	void theDatabaseRefusesToUpdateOrDeleteAVersion() throws Exception {
		json(upload("resume.pdf", pdf(1000, 18), "Java v3"), 201);

		assertThatThrownBy(() -> jdbc.update("delete from resumes_version")).isInstanceOf(DataAccessException.class)
			.hasMessageContaining("never updated or deleted");
		assertThatThrownBy(() -> jdbc.update("update resumes_version set label = 'edited'"))
			.isInstanceOf(DataAccessException.class)
			.hasMessageContaining("never updated or deleted");
		assertThat(jdbc.queryForObject("select label from resumes_version", String.class)).isEqualTo("Java v3");
	}

	@Test
	void anApplicationCannotNameAVersionThatIsNotStored() {
		assertThatThrownBy(() -> jdbc.update("insert into tracking_application (id, company, title, work_mode,"
				+ " applied_at, channel, resume_hash, contact_updated_at, status, created_at, updated_at)"
				+ " values (?, 'Acme', 'Dev', 'UNKNOWN', current_date, 'PORTAL', ?, now(), 'APPLIED', now(), now())",
				UUID.randomUUID(), "b".repeat(64))).isInstanceOf(DataAccessException.class);
	}

	/** A qualifying posting Mark as applied accepts. */
	private UUID posting() {
		UUID id = UUID.randomUUID();
		jdbc.update("""
				insert into sourcing_posting (id, url, apply_url, company, title, work_mode, location,
				    location_restrictions, date_semantic, description, normalized_company, normalized_title,
				    normalized_location, first_seen_at, stage)
				values (?, ?, ?, 'Simelabs', 'Java Developer', 'HYBRID', 'Kochi', '{}', 'PUBLISHED', 'Java.',
				    'simelabs', 'java developer', 'kochi', ?, 'SCORED')""", id, "https://example.com/" + id,
				"https://apply.example.com/" + id, Timestamp.from(NOW.minus(Duration.ofHours(1))));
		return id;
	}

	/** A PDF-looking file of {@code size} bytes, different for each {@code seed}. */
	private static byte[] pdf(int size, int seed) {
		byte[] bytes = new byte[size];
		Arrays.fill(bytes, (byte) ('a' + seed % 26));
		byte[] head = ("%PDF-1.7\n% seed " + seed + "\n").getBytes(StandardCharsets.US_ASCII);
		System.arraycopy(head, 0, bytes, 0, head.length);
		return bytes;
	}

	private static String sha256(byte[] bytes) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
	}

	private List<String> storedFiles() throws IOException {
		try (Stream<Path> files = Files.list(STORE)) {
			return files.map(file -> file.getFileName().toString()).sorted().toList();
		}
	}

	private record Part(String name, String fileName, byte[] content) {
	}

	private HttpResponse<String> upload(String fileName, byte[] content, String label) throws Exception {
		List<Part> parts = label == null ? List.of(new Part("file", fileName, content))
				: List.of(new Part("file", fileName, content),
						new Part("label", null, label.getBytes(StandardCharsets.UTF_8)));
		return send(multipart(parts));
	}

	/** A multipart/form-data upload as a browser's FormData sends it: the label part has no Content-Type. */
	private HttpRequest multipart(List<Part> parts) throws IOException {
		String boundary = "----resumes-it-" + UUID.randomUUID();
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		for (Part part : parts) {
			body.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
			if (part.fileName() != null) {
				body.write(("Content-Disposition: form-data; name=\"" + part.name() + "\"; filename=\""
						+ part.fileName() + "\"\r\nContent-Type: application/pdf\r\n\r\n")
					.getBytes(StandardCharsets.UTF_8));
			}
			else {
				body.write(("Content-Disposition: form-data; name=\"" + part.name() + "\"\r\n\r\n")
					.getBytes(StandardCharsets.UTF_8));
			}
			body.write(part.content());
			body.write("\r\n".getBytes(StandardCharsets.UTF_8));
		}
		body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
		return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/resumes"))
			.header("Content-Type", "multipart/form-data; boundary=" + boundary)
			.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
			.build();
	}

	private HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
		return client.send(request, HttpResponse.BodyHandlers.ofString());
	}

	private HttpResponse<String> send(String method, String path, String body)
			throws IOException, InterruptedException {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
		if (body != null) {
			request.header("Content-Type", "application/json");
		}
		request.method(method,
				body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
		return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	private HttpResponse<String> get(String path) throws IOException, InterruptedException {
		return send("GET", path, null);
	}

	private HttpResponse<byte[]> open(String hash) throws IOException, InterruptedException {
		return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/resumes/" + hash))
			.GET()
			.build(), HttpResponse.BodyHandlers.ofByteArray());
	}

	private static JsonNode json(HttpResponse<String> response, int status) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		return JSON.readTree(response.body());
	}

	private static void assertProblem(HttpResponse<String> response, int status, String detail) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("application/problem+json"));
		JsonNode problem = JSON.readTree(response.body());
		assertThat(problem.get("status").asInt()).isEqualTo(status);
		if (detail != null) {
			assertThat(problem.get("detail").asString()).contains(detail);
		}
	}

	private int count(String sql) {
		Integer count = jdbc.queryForObject(sql, Integer.class);
		return count == null ? 0 : count;
	}

	private static Path temporaryStore() {
		try {
			// A fresh parent per run, so the store directory sits next to nothing but this test's own files.
			return Files.createDirectories(Files.createTempDirectory("resumes-it-").resolve("store"));
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}

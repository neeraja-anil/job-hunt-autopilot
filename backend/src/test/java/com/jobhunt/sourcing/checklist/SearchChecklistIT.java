package com.jobhunt.sourcing.checklist;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import com.jobhunt.JobHuntApplication;
import com.jobhunt.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.postgresql.PostgreSQLContainer;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The daily search-link checklist end to end (AD-21): real server, real Postgres, a fixed and settable clock, and the
 * shipped candidate profile. Covers every row of the story's I/O matrix. Links are compared as text and never
 * requested.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, SearchChecklistIT.FixedClockConfig.class })
class SearchChecklistIT {

	/** 2026-11-03 08:30 IST. */
	private static final Instant MORNING = Instant.parse("2026-11-03T03:00:00Z");

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final HttpClient client = HttpClient.newHttpClient();

	@LocalServerPort
	private int port;

	@Autowired
	private SettableClock clock;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private SearchChecklistService service;

	@Autowired
	private PostgreSQLContainer postgres;

	@TempDir
	Path dir;

	@BeforeEach
	void startWithNoChecklistDays() {
		jdbc.execute("truncate sourcing_search_link, sourcing_checklist_day");
		clock.set(MORNING);
	}

	@Test
	void firstViewOfTheDayCreatesTwelveUntickedLinksFromTheProfile() throws Exception {
		JsonNode today = getToday(port);

		assertThat(today.get("istDate").asString()).isEqualTo("2026-11-03");
		List<JsonNode> links = links(today);
		assertThat(links).extracting(link -> link.get("site").asString() + " " + link.get("label").asString())
			.containsExactly("LINKEDIN Remote (Worldwide)", "LINKEDIN Kochi (on-site or hybrid)",
					"LINKEDIN Bangalore (on-site or hybrid)", "LINKEDIN Kerala (on-site or hybrid)", "NAUKRI Remote",
					"NAUKRI Kochi (on-site or hybrid)", "NAUKRI Bangalore (on-site or hybrid)",
					"NAUKRI Kerala (on-site or hybrid)", "INDEED Remote", "INDEED Kochi (any work mode)",
					"INDEED Bangalore (any work mode)", "INDEED Kerala (any work mode)");
		assertThat(links).allSatisfy(link -> assertThat(link.get("openedAt").isNull()).isTrue());
		assertThat(links.get(0).get("url").asString()).startsWith("https://www.linkedin.com/jobs/search/?")
			.contains("f_TPR=r86400")
			.contains("f_WT=2")
			.contains("location=Worldwide");
		assertThat(links.get(1).get("url").asString()).contains("location=Kochi")
			.contains("f_WT=1%2C3")
			.endsWith("&geoId=100100512&distance=50");
		assertThat(QueryParams.of(links.get(2).get("url").asString())).containsEntry("geoId", List.of("105214831"))
			.containsEntry("distance", List.of("50"));
		assertThat(List.of(links.get(0), links.get(3))).as("the remote link, and Kerala, which has no geoId")
			.allSatisfy(link -> assertThat(QueryParams.of(link.get("url").asString())).doesNotContainKeys("geoId",
					"distance"));
		assertThat(links.subList(4, 12)).as("Naukri and Indeed links")
			.allSatisfy(link -> assertThat(link.get("url").asString()).doesNotContain("geoId").doesNotContain("distance"));
		assertThat(links.get(4).get("url").asString()).startsWith("https://www.naukri.com/java-developer-")
			.contains("-jobs?")
			.contains("jobAge=1")
			.contains("wfhType=2")
			.doesNotContain("&l=");
		assertThat(links.get(5).get("url").asString()).contains("-jobs-in-kochi?")
			.contains("l=Kochi")
			.contains("wfhType=0&wfhType=3");
		assertThat(links.get(6).get("url").asString()).contains("-jobs-in-bangalore?");
		assertThat(jdbc.queryForObject("select count(*) from sourcing_checklist_day", Integer.class)).isEqualTo(1);
		assertThat(jdbc.queryForObject("select created_at from sourcing_checklist_day", Instant.class))
			.isEqualTo(MORNING);
	}

	@Test
	void repeatViewsReturnTheSameLinks() throws Exception {
		JsonNode first = getToday(port);
		clock.set(MORNING.plusSeconds(6 * 3600));

		assertThat(getToday(port)).isEqualTo(first);
		assertThat(jdbc.queryForObject("select count(*) from sourcing_search_link", Integer.class)).isEqualTo(12);
	}

	@Test
	void aRestartWithAnEditedProfileKeepsTheDaysLinksAndTicks() throws Exception {
		JsonNode before = getToday(port);
		String tickedId = links(before).get(2).get("id").asString();
		assertThat(putOpened(port, tickedId, true).statusCode()).isEqualTo(200);
		JsonNode ticked = getToday(port);

		String original = Files.readString(Path.of("src/test/resources/candidate-profile.yaml"));
		// Kochi's geoId goes with it: a geoId for a place not in onsite_hybrid fails startup.
		String edited = original.replace("    - Kochi\n", "    - Chennai\n")
			.replace("    Kochi: 100100512\n", "")
			.replace("  - Java Developer\n", "  - Kotlin Developer\n");
		assertThat(edited).as("the profile edits applied")
			.isNotEqualTo(original)
			.contains("    - Chennai\n")
			.doesNotContain("Kochi: 100100512")
			.contains("  - Kotlin Developer\n");
		Path editedProfile = Files.writeString(dir.resolve("candidate-profile.yaml"), edited);

		try (ConfigurableApplicationContext restarted = restart(editedProfile)) {
			int restartedPort = ((WebServerApplicationContext) restarted).getWebServer().getPort();

			JsonNode after = getToday(restartedPort);

			assertThat(after).isEqualTo(ticked);
			assertThat(after.toString()).doesNotContain("Chennai").doesNotContain("Kotlin");
			assertThat(links(after).get(2).get("openedAt").isNull()).isFalse();

			// The edited profile is used from the next IST day, which starts at 18:30Z.
			restarted.getBean(SettableClock.class).set(Instant.parse("2026-11-03T18:30:00Z"));
			JsonNode nextDay = getToday(restartedPort);

			assertThat(nextDay.get("istDate").asString()).isEqualTo("2026-11-04");
			assertThat(links(nextDay)).extracting(link -> link.get("label").asString())
				.contains("Chennai (on-site or hybrid)");
			assertThat(links(nextDay)).filteredOn(link -> link.get("site").asString().equals("LINKEDIN"))
				.extracting(link -> QueryParams.of(link.get("url").asString()).get("geoId"))
				.as("Worldwide, Chennai, Bangalore, Kerala")
				.containsExactly(null, null, List.of("105214831"), null);
			assertThat(links(nextDay)).allSatisfy(link -> assertThat(QueryParams.of(link.get("url").asString())
				.values()
				.toString()).contains("Kotlin Developer"));
		}
	}

	@Test
	void theIstDateRollsOverAt1830Utc() throws Exception {
		clock.set(Instant.parse("2026-11-03T18:29:59Z"));
		JsonNode lastSecond = getToday(port);
		clock.set(Instant.parse("2026-11-03T18:30:00Z"));
		JsonNode nextDay = getToday(port);

		assertThat(lastSecond.get("istDate").asString()).isEqualTo("2026-11-03");
		assertThat(nextDay.get("istDate").asString()).isEqualTo("2026-11-04");
		assertThat(ids(nextDay)).doesNotContainAnyElementsOf(ids(lastSecond));
		assertThat(jdbc.queryForObject("select count(*) from sourcing_checklist_day", Integer.class)).isEqualTo(2);
	}

	@Test
	void tickingAndUntickingPersistsAcrossReloads() throws Exception {
		String id = links(getToday(port)).get(5).get("id").asString();
		Instant tickedAt = MORNING.plusSeconds(90);
		clock.set(tickedAt.plusNanos(123_456_789));

		HttpResponse<String> ticked = putOpened(port, id, true);

		assertThat(ticked.statusCode()).isEqualTo(200);
		// Kept to the microsecond, as stored, so the response and later reads agree.
		assertThat(Instant.parse(JSON.readTree(ticked.body()).get("openedAt").asString()))
			.isEqualTo(tickedAt.plusNanos(123_456_000));
		assertThat(openedAt(getToday(port), id)).isEqualTo(tickedAt.plusNanos(123_456_000));

		clock.set(tickedAt.plusSeconds(60));
		putOpened(port, id, true);
		assertThat(openedAt(getToday(port), id)).as("a second tick keeps the first time")
			.isEqualTo(tickedAt.plusNanos(123_456_000));

		HttpResponse<String> unticked = putOpened(port, id, false);

		assertThat(unticked.statusCode()).isEqualTo(200);
		assertThat(JSON.readTree(unticked.body()).get("openedAt").isNull()).isTrue();
		assertThat(openedAt(getToday(port), id)).isNull();
		assertThat(links(getToday(port))).allSatisfy(link -> assertThat(link.get("openedAt").isNull()).isTrue());
	}

	@Test
	void tickingAnUnknownLinkIs404ProblemDetail() throws Exception {
		getToday(port);

		HttpResponse<String> response = putOpened(port, UUID.randomUUID().toString(), true);

		assertThat(response.statusCode()).isEqualTo(404);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("application/problem+json"));
		assertThat(JSON.readTree(response.body()).get("status").asInt()).isEqualTo(404);
	}

	@Test
	void aTickWithoutTheOpenedFieldIs400ProblemDetail() throws Exception {
		String id = links(getToday(port)).getFirst().get("id").asString();

		HttpResponse<String> response = send(port, HttpRequest.newBuilder(uri(port, "/api/sourcing/checklist/links/"
				+ id + "/opened"))
			.header("Content-Type", "application/json")
			.PUT(HttpRequest.BodyPublishers.ofString("{}")));

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
				type -> assertThat(type).startsWith("application/problem+json"));
	}

	@Test
	void concurrentFirstViewsCreateExactlyOneDay() throws Exception {
		int viewers = 8;
		for (int round = 0; round < 5; round++) {
			clock.set(MORNING.plusSeconds(round * 86_400L));
			CyclicBarrier start = new CyclicBarrier(viewers);
			List<Future<SearchChecklist>> views = new ArrayList<>();
			try (ExecutorService pool = Executors.newFixedThreadPool(viewers)) {
				for (int i = 0; i < viewers; i++) {
					views.add(pool.submit(() -> {
						start.await();
						return service.today();
					}));
				}
			}
			SearchChecklist first = views.getFirst().get();
			for (Future<SearchChecklist> view : views) {
				assertThat(view.get()).isEqualTo(first);
			}
			assertThat(first.links()).hasSize(12);
		}
		assertThat(jdbc.queryForObject("select count(*) from sourcing_checklist_day", Integer.class)).isEqualTo(5);
		assertThat(jdbc.queryForObject("select count(*) from sourcing_search_link", Integer.class)).isEqualTo(60);
	}

	/** A second app instance on the same database: a restart, with an edited profile file. */
	private ConfigurableApplicationContext restart(Path profile) {
		return new SpringApplicationBuilder(JobHuntApplication.class, FixedClockConfig.class)
			.web(WebApplicationType.SERVLET)
			// Command-line arguments, so they override application.yml as the Compose environment does.
			.run("--server.port=0", "--spring.jmx.enabled=false", "--jobhunt.profile.path=" + profile,
					"--spring.datasource.url=" + postgres.getJdbcUrl(),
					"--spring.datasource.username=" + postgres.getUsername(),
					"--spring.datasource.password=" + postgres.getPassword(),
					"--restart.clock.instant=" + clock.instant());
	}

	private JsonNode getToday(int serverPort) throws IOException, InterruptedException {
		HttpResponse<String> response = send(serverPort,
				HttpRequest.newBuilder(uri(serverPort, "/api/sourcing/checklist/today")).GET());
		assertThat(response.statusCode()).isEqualTo(200);
		return JSON.readTree(response.body());
	}

	private HttpResponse<String> putOpened(int serverPort, String id, boolean opened)
			throws IOException, InterruptedException {
		return send(serverPort, HttpRequest.newBuilder(uri(serverPort, "/api/sourcing/checklist/links/" + id + "/opened"))
			.header("Content-Type", "application/json")
			.PUT(HttpRequest.BodyPublishers.ofString("{\"opened\":" + opened + "}")));
	}

	private HttpResponse<String> send(int serverPort, HttpRequest.Builder request)
			throws IOException, InterruptedException {
		return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}

	private static URI uri(int serverPort, String path) {
		return URI.create("http://localhost:" + serverPort + path);
	}

	private static List<JsonNode> links(JsonNode checklist) {
		List<JsonNode> links = new ArrayList<>();
		checklist.get("links").forEach(links::add);
		return links;
	}

	private static List<String> ids(JsonNode checklist) {
		return links(checklist).stream().map(link -> link.get("id").asString()).toList();
	}

	private static Instant openedAt(JsonNode checklist, String id) {
		JsonNode openedAt = links(checklist).stream()
			.filter(link -> link.get("id").asString().equals(id))
			.findFirst()
			.orElseThrow()
			.get("openedAt");
		return openedAt.isNull() ? null : Instant.parse(openedAt.asString());
	}

	/**
	 * Replaces the platform clock with a settable one. In the restarted instance it starts at
	 * {@code restart.clock.instant}, the test clock's time when the restart began.
	 */
	@TestConfiguration(proxyBeanMethods = false)
	static class FixedClockConfig {

		@Bean
		@Primary
		SettableClock settableClock(org.springframework.core.env.Environment environment) {
			String start = environment.getProperty("restart.clock.instant");
			return new SettableClock(start == null ? MORNING : Instant.parse(start));
		}

	}

	static final class SettableClock extends Clock {

		private final AtomicReference<Instant> now;

		SettableClock(Instant start) {
			this.now = new AtomicReference<>(start);
		}

		void set(Instant instant) {
			now.set(instant);
		}

		@Override
		public Instant instant() {
			return now.get();
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			throw new UnsupportedOperationException("the platform clock is UTC");
		}

	}

}

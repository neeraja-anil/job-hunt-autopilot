package com.jobhunt.sourcing.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.jobhunt.platform.http.FakeOutboundHttp;
import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.WorkMode;
import org.junit.jupiter.api.Test;

/** A saved Greenhouse board (Vercel's, trimmed): no request leaves the JVM. */
class GreenhouseJobSourceTest {

	private static final String BOARD = "https://boards-api.greenhouse.io/v1/boards/vercel/jobs?content=true";

	private static final WatchedBoard VERCEL = new WatchedBoard("Vercel Inc", AtsType.GREENHOUSE, "vercel");

	private final FakeOutboundHttp http = new FakeOutboundHttp();

	private final GreenhouseJobSource source = new GreenhouseJobSource(http, Duration.ZERO);

	@Test
	void mapsEveryFieldOfAJob() {
		http.respond(BOARD, 200, Fixtures.read("greenhouse/board.json"));

		FetchBatch batch = source.fetchBoard(VERCEL);

		assertThat(http.requested()).containsExactly(URI.create(BOARD));
		assertThat(batch.postings()).extracting(NormalizedPosting::externalId)
			.containsExactly("vercel:6231864004", "vercel:5999792004");
		assertThat(batch.skipped()).as("the job with no title").isEqualTo(1);
		NormalizedPosting job = batch.postings().getFirst();
		assertThat(job.sourceName()).isEqualTo("greenhouse");
		assertThat(job.url()).isEqualTo("https://job-boards.greenhouse.io/vercel/jobs/6231864004");
		assertThat(job.applyUrl()).isEqualTo(job.url());
		assertThat(job.company()).as("the watch list's company").isEqualTo("Vercel Inc");
		assertThat(job.title()).isEqualTo("Account Executive, Commercial");
		assertThat(job.location()).isEqualTo("Remote - Germany");
		assertThat(job.workMode()).as("Greenhouse has no workplace field").isEqualTo(WorkMode.UNKNOWN);
		assertThat(job.postedAt()).isEqualTo(Instant.parse("2026-10-30T18:45:41Z"));
		assertThat(job.dateSemantic()).as("updated_at is the last update").isEqualTo(DateSemantic.UPDATED);
		assertThat(job.description())
			.isEqualTo("About the role\n\nYou will build & run Java services.\n\n- Spring Boot\n- PostgreSQL");
		assertThat(job.salaryText()).isNull();
		assertThat(job.publishedContacts()).isEmpty();
	}

	@Test
	void aBoardThatDoesNotExistIsNotFound() {
		http.respond(BOARD, 404, "{\"status\":404,\"error\":\"Job not found\"}");

		assertThatThrownBy(() -> source.fetchBoard(VERCEL)).isInstanceOf(BoardNotFoundException.class);
	}

	@Test
	void badJsonFailsTheBoard() {
		http.respond(BOARD, 200, "<html>maintenance</html>");

		assertThatThrownBy(() -> source.fetchBoard(VERCEL)).isInstanceOf(SourceFetchException.class)
			.isNotInstanceOf(BoardNotFoundException.class)
			.hasMessageContaining("not JSON");
		http.respond(BOARD, 200, "{\"meta\":{}}");
		assertThatThrownBy(() -> source.fetchBoard(VERCEL)).hasMessageContaining("no 'jobs' array");
	}

	@Test
	void fetchesEachContextBoardOfItsAtsOnItsOwn() {
		http.respond(BOARD, 200, Fixtures.read("greenhouse/board.json"));
		WatchedBoard missing = new WatchedBoard("Missing", AtsType.GREENHOUSE, "missing");
		WatchedBoard lever = new WatchedBoard("Acme", AtsType.LEVER, "acme");
		FetchContext context = new FetchContext(Instant.parse("2026-11-03T02:30:00Z"), List.of(),
				List.of(missing, lever, VERCEL));

		List<BoardFetch> fetches = source.fetch(context);

		assertThat(fetches).extracting(BoardFetch::board).containsExactly(missing, VERCEL);
		assertThat(fetches.get(0).succeeded()).isFalse();
		assertThat(fetches.get(0).error()).contains("missing");
		assertThat(fetches.get(1).batch().postings()).hasSize(2);
		assertThat(http.requested()).as("never the Lever board").hasSize(2);
	}

}

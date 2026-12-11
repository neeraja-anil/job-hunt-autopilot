package com.jobhunt.sourcing.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;

import com.jobhunt.platform.http.FakeOutboundHttp;
import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.WorkMode;
import org.junit.jupiter.api.Test;

/** A saved Ashby board (Ashby's own, trimmed, with an unlisted and a hybrid job): no request leaves the JVM. */
class AshbyJobSourceTest {

	private static final String BOARD = "https://api.ashbyhq.com/posting-api/job-board/ashby";

	private static final WatchedBoard ASHBY = new WatchedBoard("Ashby", AtsType.ASHBY, "ashby");

	private final FakeOutboundHttp http = new FakeOutboundHttp();

	private final AshbyJobSource source = new AshbyJobSource(http, Duration.ZERO);

	@Test
	void mapsEveryFieldOfAListedJob() {
		http.respond(BOARD, 200, Fixtures.read("ashby/board.json"));

		FetchBatch batch = source.fetchBoard(ASHBY);

		assertThat(http.requested()).containsExactly(URI.create(BOARD));
		assertThat(batch.postings()).extracting(NormalizedPosting::externalId)
			.as("the unlisted job is left out")
			.containsExactly("ashby:7458d4e9-da2e-47bd-98cb-adfda43d42b2", "ashby:86a60834-ba64-484d-9658-afa1bc97a957",
					"ashby:d573471b-2005-482c-9fbf-d1df9550cb57");
		assertThat(batch.skipped()).isZero();
		NormalizedPosting job = batch.postings().getFirst();
		assertThat(job.sourceName()).isEqualTo("ashby");
		assertThat(job.url()).isEqualTo("https://jobs.ashbyhq.com/Ashby/7458d4e9-da2e-47bd-98cb-adfda43d42b2");
		assertThat(job.applyUrl()).isEqualTo(job.url() + "/application");
		assertThat(job.company()).isEqualTo("Ashby");
		assertThat(job.title()).isEqualTo("Engineering Manager - EU");
		assertThat(job.location()).isEqualTo("Remote - European Union");
		assertThat(job.postedAt()).isEqualTo(Instant.parse("2024-03-04T14:29:08.532Z"));
		assertThat(job.dateSemantic()).isEqualTo(DateSemantic.PUBLISHED);
		assertThat(job.description()).isEqualTo("We build hiring software.\n\n- Java\n- Kotlin");
	}

	@Test
	void readsTheWorkModeFromWorkplaceTypeThenIsRemote() {
		http.respond(BOARD, 200, Fixtures.read("ashby/board.json"));

		assertThat(source.fetchBoard(ASHBY).postings()).extracting(NormalizedPosting::workMode)
			.containsExactly(WorkMode.REMOTE, WorkMode.HYBRID, WorkMode.REMOTE);
	}

	@Test
	void aBoardThatDoesNotExistIsNotFound() {
		http.respond(BOARD, 404, "Not Found");

		assertThatThrownBy(() -> source.fetchBoard(ASHBY)).isInstanceOf(BoardNotFoundException.class);
	}

	@Test
	void badJsonFailsTheBoard() {
		http.respond(BOARD, 200, "{\"jobs\": [");

		assertThatThrownBy(() -> source.fetchBoard(ASHBY)).isInstanceOf(SourceFetchException.class)
			.hasMessageContaining("not JSON");
	}

}

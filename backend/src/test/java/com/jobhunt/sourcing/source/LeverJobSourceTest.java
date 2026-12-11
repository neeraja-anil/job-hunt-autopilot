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

/** A saved Lever board (Lever's demo board, trimmed): no request leaves the JVM. */
class LeverJobSourceTest {

	private static final String BOARD = "https://api.lever.co/v0/postings/leverdemo?mode=json";

	private static final WatchedBoard DEMO = new WatchedBoard("Lever Demo", AtsType.LEVER, "leverdemo");

	private final FakeOutboundHttp http = new FakeOutboundHttp();

	private final LeverJobSource source = new LeverJobSource(http, Duration.ZERO);

	@Test
	void mapsEveryFieldOfAPosting() {
		http.respond(BOARD, 200, Fixtures.read("lever/board.json"));

		FetchBatch batch = source.fetchBoard(DEMO);

		assertThat(http.requested()).containsExactly(URI.create(BOARD));
		assertThat(batch.postings()).hasSize(4);
		assertThat(batch.skipped()).isZero();
		NormalizedPosting job = batch.postings().getFirst();
		assertThat(job.sourceName()).isEqualTo("lever");
		assertThat(job.externalId()).isEqualTo("leverdemo:ad208490-4052-4f91-a57e-433f2d1e484b");
		assertThat(job.url()).isEqualTo("https://jobs.lever.co/leverdemo/ad208490-4052-4f91-a57e-433f2d1e484b");
		assertThat(job.applyUrl()).isEqualTo(job.url() + "/apply");
		assertThat(job.company()).isEqualTo("Lever Demo");
		assertThat(job.title()).isEqualTo("Customer Success Manager");
		assertThat(job.location()).isEqualTo("Atlanta, Georgia");
		assertThat(job.workMode()).isEqualTo(WorkMode.HYBRID);
		assertThat(job.postedAt()).isEqualTo(Instant.ofEpochMilli(1788199939703L));
		assertThat(job.dateSemantic()).as("createdAt is the creation time").isEqualTo(DateSemantic.PUBLISHED);
		assertThat(job.description()).isEqualTo("Join our team building Java services.\n\nSkill Set:\n\n"
				+ "- 3+ years of Java\n- Spring Boot\n\nWe offer remote-friendly hours.");
		assertThat(job.salaryText()).isEqualTo("USD 85,000–175,000 per year");
	}

	@Test
	void readsTheWorkModeFromWorkplaceType() {
		http.respond(BOARD, 200, Fixtures.read("lever/board.json"));

		assertThat(source.fetchBoard(DEMO).postings()).extracting(NormalizedPosting::workMode)
			.containsExactly(WorkMode.HYBRID, WorkMode.ONSITE, WorkMode.REMOTE, WorkMode.UNKNOWN);
	}

	@Test
	void aBoardThatDoesNotExistIsNotFound() {
		http.respond(BOARD, 404, "{\"ok\":false,\"error\":\"Document not found\"}");

		assertThatThrownBy(() -> source.fetchBoard(DEMO)).isInstanceOf(BoardNotFoundException.class);
	}

	@Test
	void badJsonFailsTheBoard() {
		http.respond(BOARD, 200, "not json");
		assertThatThrownBy(() -> source.fetchBoard(DEMO)).isInstanceOf(SourceFetchException.class)
			.hasMessageContaining("not JSON");

		http.respond(BOARD, 200, "{\"postings\":[]}");
		assertThatThrownBy(() -> source.fetchBoard(DEMO)).hasMessageContaining("not an array");
	}

}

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

/** A saved Workable account (Hugging Face's, trimmed, with a hybrid job): no request leaves the JVM. */
class WorkableJobSourceTest {

	private static final String BOARD = "https://www.workable.com/api/accounts/huggingface?details=true";

	private static final WatchedBoard HF = new WatchedBoard("Hugging Face", AtsType.WORKABLE, "huggingface");

	private final FakeOutboundHttp http = new FakeOutboundHttp();

	private final WorkableJobSource source = new WorkableJobSource(http, Duration.ZERO);

	@Test
	void mapsEveryFieldOfAJob() {
		http.respond(BOARD, 200, Fixtures.read("workable/board.json"));

		FetchBatch batch = source.fetchBoard(HF);

		assertThat(http.requested()).containsExactly(URI.create(BOARD));
		assertThat(batch.postings()).extracting(NormalizedPosting::externalId)
			.containsExactly("huggingface:81B46579FE", "huggingface:DB4D7C0EC8", "huggingface:19A136F8E2");
		NormalizedPosting job = batch.postings().getFirst();
		assertThat(job.sourceName()).isEqualTo("workable");
		assertThat(job.url()).isEqualTo("https://apply.workable.com/j/81B46579FE");
		assertThat(job.applyUrl()).isEqualTo("https://apply.workable.com/j/81B46579FE/apply");
		assertThat(job.company()).isEqualTo("Hugging Face");
		assertThat(job.title()).isEqualTo("Open-Source Machine Learning Engineer - EMEA Remote");
		assertThat(job.location()).isEqualTo("Paris, Île-de-France, France");
		assertThat(job.postedAt()).as("the start of 2026-05-29 in IST").isEqualTo(Instant.parse("2026-05-28T18:30:00Z"));
		assertThat(job.dateSemantic()).isEqualTo(DateSemantic.DATE_ONLY);
		assertThat(job.description()).isEqualTo(
				"At Hugging Face, we build & share open-source ML tools.\n\nAbout the Role\n\n- Python\n- Java");
		assertThat(batch.postings().get(1).location()).as("blank city and state are left out").isEqualTo("France");
	}

	@Test
	void readsTheWorkModeFromWorkplaceTypeThenTelecommuting() {
		http.respond(BOARD, 200, Fixtures.read("workable/board.json"));

		assertThat(source.fetchBoard(HF).postings()).extracting(NormalizedPosting::workMode)
			.containsExactly(WorkMode.REMOTE, WorkMode.REMOTE, WorkMode.HYBRID);
	}

	@Test
	void anUnreadableDateIsAbsent() {
		assertThat(WorkableJobSource.publishedOn("29/05/2026")).isNull();
		assertThat(WorkableJobSource.publishedOn(null)).isNull();
	}

	@Test
	void aBoardThatDoesNotExistIsNotFound() {
		http.respond(BOARD, 404, "Not Found");

		assertThatThrownBy(() -> source.fetchBoard(HF)).isInstanceOf(BoardNotFoundException.class);
	}

	@Test
	void badJsonFailsTheBoard() {
		http.respond(BOARD, 200, "[1, 2]");

		assertThatThrownBy(() -> source.fetchBoard(HF)).isInstanceOf(SourceFetchException.class)
			.hasMessageContaining("not an object");
	}

}

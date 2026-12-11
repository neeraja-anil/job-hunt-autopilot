package com.jobhunt.inbox.runhealth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.jobhunt.pipeline.RunKind;
import com.jobhunt.pipeline.RunStatus;
import com.jobhunt.pipeline.RunSummary;
import com.jobhunt.pipeline.RunSummary.RunSourceSummary;
import com.jobhunt.pipeline.RunTrigger;
import org.junit.jupiter.api.Test;

/** The zero-results rule: the I/O-matrix rows it decides, and its edges. */
class ZeroResultsTest {

	private static final Instant T = Instant.parse("2026-11-04T00:00:00Z");

	private static RunSummary run(RunStatus status, RunSourceSummary... sources) {
		return new RunSummary(UUID.randomUUID(), RunKind.FULL, RunTrigger.CRON, status, T, T, null, 0, 0, 0,
				List.of(sources));
	}

	private static RunSourceSummary fetched(String source, int fetched) {
		return new RunSourceSummary(source, fetched, 0, 0, null);
	}

	@Test
	void flagsASourceThatFetchedNothingOnBothOfTheLastTwoRuns() {
		List<RunSummary> runs = List.of(run(RunStatus.SUCCESS, fetched("infopark", 0), fetched("jobicy", 30)),
				run(RunStatus.SUCCESS, fetched("infopark", 0), fetched("jobicy", 12)));

		assertThat(ZeroResults.flagged(runs)).containsExactly("infopark");
	}

	@Test
	void doesNotFlagASourceThatFetchedNothingOnlyOnce() {
		List<RunSummary> runs = List.of(run(RunStatus.SUCCESS, fetched("infopark", 0)),
				run(RunStatus.SUCCESS, fetched("infopark", 12)));

		assertThat(ZeroResults.flagged(runs)).isEmpty();
	}

	@Test
	void onlyTheLastTwoRunsCount() {
		List<RunSummary> runs = List.of(run(RunStatus.SUCCESS, fetched("infopark", 0)),
				run(RunStatus.PARTIAL, fetched("infopark", 0)), run(RunStatus.SUCCESS, fetched("infopark", 7)));

		assertThat(ZeroResults.flagged(runs)).containsExactly("infopark");
	}

	@Test
	void flagsEverySuchSourceSortedByName() {
		List<RunSummary> runs = List.of(
				run(RunStatus.FAILED, new RunSourceSummary("jobicy", 0, 0, 0, "HTTP 503"), fetched("himalayas", 0)),
				run(RunStatus.FAILED, fetched("himalayas", 0), new RunSourceSummary("jobicy", 0, 0, 0, "HTTP 503")));

		assertThat(ZeroResults.flagged(runs)).as("a failed source fetched nothing too").containsExactly("himalayas", "jobicy");
	}

	@Test
	void needsTwoRunsAndTheSourceInBoth() {
		assertThat(ZeroResults.flagged(List.of())).isEmpty();
		assertThat(ZeroResults.flagged(List.of(run(RunStatus.SUCCESS, fetched("infopark", 0))))).isEmpty();
		assertThat(ZeroResults.flagged(List.of(run(RunStatus.SUCCESS, fetched("infopark", 0)),
				run(RunStatus.FAILED))))
			.as("the earlier Run collected nothing at all")
			.isEmpty();
	}

}

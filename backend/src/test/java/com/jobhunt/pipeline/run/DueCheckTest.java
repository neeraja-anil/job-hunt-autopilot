package com.jobhunt.pipeline.run;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;

import com.jobhunt.pipeline.RunStatus;
import com.jobhunt.pipeline.run.RunStore.StartedRun;
import com.jobhunt.platform.Ist;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The due-check rule: every I/O-matrix row it decides, and its edges. */
class DueCheckTest {

	/** 2026-11-04, IST. */
	private static ZonedDateTime today(int hour, int minute) {
		return LocalDateTime.of(2026, 11, 4, hour, minute).atZone(Ist.ZONE);
	}

	private static StartedRun run(ZonedDateTime startedAt, RunStatus status) {
		return new StartedRun(startedAt.toInstant(), status);
	}

	private static boolean shouldStart(ZonedDateTime now, StartedRun... runs) {
		return DueCheck.shouldStart(now, Arrays.asList(runs));
	}

	@Test
	void theMorningCronStartsTheDaysFirstRun() {
		assertThat(shouldStart(today(5, 30))).isTrue();
	}

	@Test
	void aLaptopThatWokeLateStartsTheRunAtTheNextCheck() {
		assertThat(shouldStart(today(7, 10), run(today(5, 30).minusDays(1), RunStatus.SUCCESS))).isTrue();
	}

	@ParameterizedTest
	@EnumSource(value = RunStatus.class, names = { "SUCCESS", "PARTIAL" })
	void aSuccessfulOrPartialRunSince0500IsDoneForTheDay(RunStatus status) {
		assertThat(shouldStart(today(9, 0), run(today(5, 30), status))).isFalse();
		assertThat(shouldStart(today(23, 59), run(today(5, 0), status))).as("started exactly at 05:00").isFalse();
	}

	@Test
	void nothingStartsBefore0500() {
		assertThat(shouldStart(today(4, 45), run(today(5, 30).minusDays(1), RunStatus.SUCCESS))).isFalse();
		assertThat(shouldStart(today(0, 10))).as("just after midnight").isFalse();
		assertThat(shouldStart(today(4, 59))).isFalse();
		assertThat(shouldStart(today(5, 0))).as("05:00 itself").isTrue();
	}

	@Test
	void aFailedRunIsRetriedUntilThreeFullRunsStartedToday() {
		assertThat(shouldStart(today(5, 45), run(today(5, 30), RunStatus.FAILED))).isTrue();
		assertThat(shouldStart(today(6, 0), run(today(5, 30), RunStatus.FAILED), run(today(5, 45), RunStatus.FAILED)))
			.isTrue();
		assertThat(shouldStart(today(6, 15), run(today(5, 30), RunStatus.FAILED), run(today(5, 45), RunStatus.FAILED),
				run(today(6, 0), RunStatus.FAILED)))
			.as("three full Runs today")
			.isFalse();
	}

	@Test
	void aRunningRunBlocksAnother() {
		assertThat(shouldStart(today(5, 45), run(today(5, 30), RunStatus.RUNNING))).isFalse();
	}

	@Test
	void anInterruptedRunCountsAsFailed() {
		assertThat(shouldStart(today(8, 0), run(today(5, 30), RunStatus.FAILED))).isTrue();
	}

	@Test
	void runsBefore0500TodayDoNotCount() {
		List<StartedRun> beforeFive = List.of(run(today(4, 30), RunStatus.SUCCESS), run(today(4, 40), RunStatus.FAILED),
				run(today(4, 50), RunStatus.FAILED), run(today(4, 55), RunStatus.FAILED));
		assertThat(DueCheck.shouldStart(today(5, 15), beforeFive)).isTrue();
	}

	@Test
	void theTimeIsJudgedInIstWhateverZoneItIsGivenIn() {
		// 2026-11-03 23:30 UTC is 2026-11-04 05:00 IST.
		ZonedDateTime utc = LocalDateTime.of(2026, 11, 3, 23, 30).atZone(ZoneOffset.UTC);
		assertThat(shouldStart(utc)).isTrue();
		assertThat(shouldStart(utc, run(today(5, 0), RunStatus.SUCCESS))).isFalse();
		assertThat(DueCheck.windowStart(utc)).isEqualTo(today(5, 0).toInstant());
		assertThat(DueCheck.windowStart(today(4, 0))).as("before 05:00: today's window has not opened")
			.isEqualTo(today(5, 0).toInstant());
	}

}

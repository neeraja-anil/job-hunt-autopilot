package com.jobhunt.pipeline.run;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.List;

import com.jobhunt.pipeline.RunStatus;
import com.jobhunt.pipeline.run.RunStore.StartedRun;
import com.jobhunt.platform.Ist;

/**
 * The due-check rule (AD-13), a pure function of the IST time and the day's full Runs. The 05:30 cron uses it too:
 * it is just an early due-check, so it never doubles a Run the due-check already started.
 */
final class DueCheck {

	/** The IST time from which a day's morning Run is due. */
	static final LocalTime DAY_START = LocalTime.of(5, 0);

	/** At most this many full Runs start on their own per IST day, so a source that is down is not retried all day. */
	static final int MAX_FULL_RUNS_PER_DAY = 3;

	private DueCheck() {
	}

	/** 05:00 IST of {@code nowIst}'s IST date: the start of the window whose full Runs count as today's. */
	static Instant windowStart(ZonedDateTime nowIst) {
		return nowIst.withZoneSameInstant(Ist.ZONE).toLocalDate().atTime(DAY_START).atZone(Ist.ZONE).toInstant();
	}

	/**
	 * Whether a full Run should start now. It should when the IST time is 05:00 or later, and among the full Runs
	 * started since 05:00 IST today: none is running, none ended {@code SUCCESS} or {@code PARTIAL}, and fewer than
	 * {@value #MAX_FULL_RUNS_PER_DAY} started.
	 * @param fullRuns full Runs; any started before 05:00 IST today are ignored
	 */
	static boolean shouldStart(ZonedDateTime nowIst, List<StartedRun> fullRuns) {
		ZonedDateTime ist = nowIst.withZoneSameInstant(Ist.ZONE);
		if (ist.toLocalTime().isBefore(DAY_START)) {
			return false;
		}
		Instant since = windowStart(ist);
		List<StartedRun> today = fullRuns.stream().filter(run -> !run.startedAt().isBefore(since)).toList();
		return today.size() < MAX_FULL_RUNS_PER_DAY
				&& today.stream().noneMatch(run -> run.status() == RunStatus.RUNNING || run.status().doneForTheDay());
	}

}

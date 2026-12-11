package com.jobhunt.pipeline;

/** A Run's status (AD-22). */
public enum RunStatus {

	/** Started and not yet finished. */
	RUNNING,

	/** Every step succeeded. */
	SUCCESS,

	/** Some sources or steps failed; the rest of the Run's work is kept. */
	PARTIAL,

	/** Nothing useful was done: every source failed, a step threw, or the app stopped mid-Run ("interrupted"). */
	FAILED;

	/** Whether a full Run with this status counts as the day's morning Run, so the due-check starts no other. */
	public boolean doneForTheDay() {
		return this == SUCCESS || this == PARTIAL;
	}

}

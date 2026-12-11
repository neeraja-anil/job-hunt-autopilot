package com.jobhunt.pipeline;

/** What started a Run. */
public enum RunTrigger {

	/** The 05:30 IST cron. */
	CRON,

	/** The 15-minute due-check, which catches up after the laptop slept through 05:30. */
	DUE_CHECK,

	/** {@code POST /api/runs}: the "Run now" button. */
	MANUAL,

	/** {@code POST /api/postings/{id}/restore}: the user's Restore, a targeted Run over that posting. */
	RESTORE,

	/** {@code POST /api/postings/intake}: the user pasted a job, a targeted Run over its posting. */
	PASTE,

	/** {@code POST /api/postings/{id}/description}: the user attached a full description, a targeted Run over it. */
	ATTACH

}

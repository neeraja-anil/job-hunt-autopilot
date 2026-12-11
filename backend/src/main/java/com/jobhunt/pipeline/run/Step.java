package com.jobhunt.pipeline.run;

/** A Run's steps, in order. */
enum Step {

	/** Collects every scheduled source into the posting store; full Runs only. */
	COLLECTION,

	/** Prefilters, scores and decides each {@code NEW} posting; one step row per posting attempt. */
	SCORING,

	/** Records the hiring contacts of each {@code SCORED} posting; one step row per posting attempt. */
	CONTACTS,

	/** Drafts the application email of each {@code CONTACTS_READY} posting; one step row per posting attempt. */
	DRAFTING

}

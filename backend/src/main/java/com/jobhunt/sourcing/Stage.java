package com.jobhunt.sourcing;

/**
 * The step a posting has reached (AD-3). Stored as text. Only the {@code pipeline} module moves postings between
 * stages, through {@link PostingStages}.
 */
public enum Stage {

	NEW, PRELIM_SCORED, SCORED, CONTACTS_READY, DRAFTED, APPLIED, DROPPED, NEEDS_ATTENTION;

	/**
	 * Terminal stages take no further pipeline work. {@code DROPPED} and {@code NEEDS_ATTENTION} still go back to
	 * {@code NEW} on the user's Restore or Retry.
	 */
	public boolean terminal() {
		return this == APPLIED || this == DROPPED || this == NEEDS_ATTENTION;
	}

	/**
	 * Qualifying stages are the ones the morning view lists: scored and qualified, possibly with contacts or a draft,
	 * and not yet applied to. The user can dismiss a posting only from one of these.
	 */
	public boolean qualifying() {
		return this == SCORED || this == PRELIM_SCORED || this == CONTACTS_READY || this == DRAFTED;
	}

}

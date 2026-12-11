package com.jobhunt.contacts;

import java.util.UUID;

/**
 * Contact activity that happens outside {@code contacts}: {@code tracking} reports an application created for a
 * posting, or its status changed, so the posting's contact details are kept 90 days from then (the user's DPDP
 * decision, 2026-11-04).
 */
public interface ContactActivity {

	/**
	 * Sets the posting's last contact activity to now (the platform clock), creating its state row if it has none.
	 * Joins the caller's transaction when there is one.
	 */
	void touch(UUID postingId);

}

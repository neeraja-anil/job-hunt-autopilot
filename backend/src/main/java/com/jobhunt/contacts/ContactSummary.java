package com.jobhunt.contacts;

/**
 * What a list shows of a posting's contacts.
 * @param count contacts recorded for the posting
 * @param notFound the user marked that no contact could be found
 */
public record ContactSummary(int count, boolean notFound) {

	/** A posting with no contacts and no "not found" mark. */
	public static final ContactSummary NONE = new ContactSummary(0, false);

}

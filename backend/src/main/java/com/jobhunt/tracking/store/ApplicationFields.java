package com.jobhunt.tracking.store;

import java.time.LocalDate;
import java.util.Objects;

import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.tracking.ApplicationChannel;

/**
 * An application's fields other than its status, link and resume, as stored: the job snapshot, when and how the user
 * applied, and the hiring contact.
 * @param jobUrl an http(s) link; {@code null} when none
 * @param location {@code null} when not given
 * @param appliedAt the IST calendar date the user applied
 * @param contactEmail lower-cased; {@code null} when none
 * @param contactPhone plain text, never a {@code tel:} link; {@code null} when none
 * @param contactNotFound the user found no hiring contact; never set with a contact field
 */
public record ApplicationFields(String company, String title, String jobUrl, WorkMode workMode, String location,
		LocalDate appliedAt, ApplicationChannel channel, String contactName, String contactRole, String contactEmail,
		String contactPhone, boolean contactNotFound) {

	public ApplicationFields {
		Objects.requireNonNull(company, "company");
		Objects.requireNonNull(title, "title");
		Objects.requireNonNull(workMode, "workMode");
		Objects.requireNonNull(appliedAt, "appliedAt");
		Objects.requireNonNull(channel, "channel");
		if (contactNotFound && hasContact(contactName, contactRole, contactEmail, contactPhone)) {
			throw new IllegalArgumentException("\"not found\" with a contact field");
		}
	}

	/** Whether any of the contact name, role, email and phone is set. */
	public boolean hasContact() {
		return hasContact(contactName, contactRole, contactEmail, contactPhone);
	}

	/** These fields marked "not found"; only when no contact field is set. */
	public ApplicationFields withContactNotFound() {
		return new ApplicationFields(company, title, jobUrl, workMode, location, appliedAt, channel, null, null, null,
				null, true);
	}

	static boolean hasContact(String name, String role, String email, String phone) {
		return name != null || role != null || email != null || phone != null;
	}

}

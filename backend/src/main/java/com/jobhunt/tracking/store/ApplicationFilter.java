package com.jobhunt.tracking.store;

import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.tracking.ApplicationStatus;

/**
 * What the tracker list shows: every shown (not removed) application matching all of the given criteria.
 * @param text found, case-insensitively, anywhere in the company, role title, location or contact name; {@code null}
 * or blank for any
 * @param statuses any of these; empty for any
 * @param company the company, compared case-insensitively; {@code null} or blank for any
 * @param workMode {@code null} for any
 * @param hasContactEmail only applications with a contact email
 * @param replied only applications with a reply recorded or in status Replied ("Got reply", story 13), newest reply
 * first
 * @param postingIds only applications linked to one of these postings (the referral filter, story 14, resolved
 * through {@code contacts}); {@code null} for any, and empty matches none
 */
public record ApplicationFilter(String text, Set<ApplicationStatus> statuses, String company, WorkMode workMode,
		boolean hasContactEmail, boolean replied, Set<UUID> postingIds) {

	public static final ApplicationFilter ALL = new ApplicationFilter(null, Set.of(), null, null, false, false);

	public ApplicationFilter {
		statuses = statuses == null || statuses.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(statuses));
		text = blankToNull(text);
		company = blankToNull(company);
		postingIds = postingIds == null ? null : Set.copyOf(postingIds);
	}

	/** A filter on any posting. */
	public ApplicationFilter(String text, Set<ApplicationStatus> statuses, String company, WorkMode workMode,
			boolean hasContactEmail, boolean replied) {
		this(text, statuses, company, workMode, hasContactEmail, replied, null);
	}

	/** The same filter, limited to applications linked to {@code postingIds}. */
	public ApplicationFilter withPostingIds(Set<UUID> postingIds) {
		return new ApplicationFilter(text, statuses, company, workMode, hasContactEmail, replied, postingIds);
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

}

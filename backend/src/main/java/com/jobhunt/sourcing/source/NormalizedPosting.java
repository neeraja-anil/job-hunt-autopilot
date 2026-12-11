package com.jobhunt.sourcing.source;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import com.jobhunt.sourcing.DateSemantic;
import com.jobhunt.sourcing.PostingCredit;
import com.jobhunt.sourcing.WorkMode;

/**
 * A posting in the one shape every source produces (AD-2).
 *
 * @param sourceName the site credited for the posting (AD-15); {@value #PASTE} for a job the user pasted
 * @param externalId the posting's id at that site; {@code (sourceName, externalId)} is unique in the store
 * @param url the posting's page at the source, used as the credit link; {@code null} only for a paste with no URL
 * @param applyUrl where Apply goes, as the source's terms require; {@code null} only for a paste with no URL
 * @param company the employer, as the source names it
 * @param title the job title, as the source names it
 * @param workMode remote, hybrid, on-site or unknown
 * @param location where the work is, as displayed; blank (stored as {@code ""}) only for a paste that names none
 * @param locationRestrictions where remote candidates may be, as the source lists them; empty when unrestricted
 * @param postedAt the source's date, read according to {@code dateSemantic}; {@code null} when absent
 * @param dateSemantic what {@code postedAt} means
 * @param description plain text of the full description; {@code null} means the posting is preliminary only
 * @param salaryText the stated pay, as display text; {@code null} when not stated
 * @param publishedContacts contacts the source publishes in a structured place, each listed once; empty when none
 */
public record NormalizedPosting(String sourceName, String externalId, String url, String applyUrl, String company,
		String title, WorkMode workMode, String location, List<String> locationRestrictions, Instant postedAt,
		DateSemantic dateSemantic, String description, String salaryText,
		List<PublishedContact> publishedContacts) {

	/** The source name of a job the user pasted ({@code PostingIntake}). */
	public static final String PASTE = PostingCredit.PASTE;

	public NormalizedPosting {
		requireText(sourceName, "sourceName");
		requireText(externalId, "externalId");
		if (PASTE.equals(sourceName)) {
			// A paste may have no URL, then neither link; and it may name no location.
			if ((url == null) != (applyUrl == null)) {
				throw new IllegalArgumentException("a paste has both url and applyUrl, or neither");
			}
			if (url != null) {
				requireText(url, "url");
				requireText(applyUrl, "applyUrl");
			}
			location = location == null ? "" : location.strip();
		}
		else {
			requireText(url, "url");
			requireText(applyUrl, "applyUrl");
			requireText(location, "location");
		}
		requireText(company, "company");
		requireText(title, "title");
		Objects.requireNonNull(workMode, "workMode");
		locationRestrictions = List.copyOf(locationRestrictions);
		Objects.requireNonNull(dateSemantic, "dateSemantic");
		publishedContacts = List.copyOf(publishedContacts);
	}

	private static void requireText(String value, String name) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException(name + " must not be blank");
		}
	}

}

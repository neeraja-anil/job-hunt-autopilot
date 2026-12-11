package com.jobhunt.sourcing;

import java.util.Objects;

/**
 * One source's credit for a posting (AD-15): every view that lists postings renders one link per credit.
 * @param sourceName the source, such as {@code himalayas} or {@code infopark}; {@code paste} for a job the user
 * pasted ("Added by you")
 * @param sourceUrl that source's page for the job; {@code null} only for a paste with no URL, which has no link
 * @param site for a paste whose URL is on an assisted-only site (LinkedIn, Naukri, Indeed…), that site's name
 * ("Added by you from LinkedIn"); {@code null} otherwise
 * @param externalId the source's own id for the job, such as Infopark's job number; for a paste, the SHA-256 of its
 * normalized URL or text (AD-17), which names nothing. {@code null} only when built by hand without one
 */
public record PostingCredit(String sourceName, String sourceUrl, String site, String externalId) {

	public PostingCredit {
		Objects.requireNonNull(sourceName, "sourceName");
	}

	/** A credit with no external id. */
	public PostingCredit(String sourceName, String sourceUrl, String site) {
		this(sourceName, sourceUrl, site, null);
	}

	/** A credit with no site name and no external id. */
	public PostingCredit(String sourceName, String sourceUrl) {
		this(sourceName, sourceUrl, null, null);
	}

	/** Whether the user pasted this one. */
	public boolean pasted() {
		return PASTE.equals(sourceName);
	}

	/** The source name of a job the user pasted. */
	public static final String PASTE = "paste";

}

package com.jobhunt.sourcing.source;

import java.util.Locale;

/**
 * The applicant tracking systems whose public job boards the watch list follows (CAP-12, AD-19). Each board is read
 * through its keyless public endpoint only: never a search or directory endpoint, never an authenticated API.
 */
public enum AtsType {

	GREENHOUSE("Greenhouse", "https://job-boards.greenhouse.io/"),

	LEVER("Lever", "https://jobs.lever.co/"),

	ASHBY("Ashby", "https://jobs.ashbyhq.com/"),

	WORKABLE("Workable", "https://apply.workable.com/");

	private final String label;

	private final String boardPagePrefix;

	AtsType(String label, String boardPagePrefix) {
		this.label = label;
		this.boardPagePrefix = boardPagePrefix;
	}

	/** The {@code source_name} its postings are credited to: the ATS in lower case ({@code greenhouse}…). */
	public String sourceName() {
		return name().toLowerCase(Locale.ROOT);
	}

	/** The display name ("Greenhouse"). */
	public String label() {
		return label;
	}

	/** The board's public careers page, for the user to open. */
	public String boardPage(String token) {
		return boardPagePrefix + token;
	}

}

package com.jobhunt.sourcing;

/**
 * A job as the user pasted it (CAP-11): what they typed or copied, before any normalization. Nothing in it is ever
 * fetched (AD-9).
 * @param url the job's page, {@code http(s)} only, up to {@value PostingIntake#MAX_URL} characters; {@code null} or
 * blank when the user pasted only the text
 * @param title required
 * @param company required
 * @param location {@code null} or blank when not stated
 * @param workMode {@code null} reads as {@link WorkMode#UNKNOWN}
 * @param salaryText the stated pay as display text; {@code null} or blank when not stated
 * @param description the full description as pasted, plain text or HTML, up to
 * {@value PostingIntake#MAX_DESCRIPTION} characters; required
 */
public record PastedPosting(String url, String title, String company, String location, WorkMode workMode,
		String salaryText, String description) {
}

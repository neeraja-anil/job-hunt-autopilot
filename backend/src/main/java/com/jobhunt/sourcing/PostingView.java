package com.jobhunt.sourcing;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A posting as the morning view reads it: its canonical fields and where it is in the pipeline (AD-18). Credits are
 * read separately, in one batch ({@link PostingQueries#credits}).
 * @param url the first source's job URL
 * @param applyUrl where the user applies
 * @param salaryText the stated pay as display text; {@code null} when not stated
 * @param postedAt the first source's posting date; {@code null} when it gave none
 * @param firstSeenAt when the posting was first stored; never changes (AD-4)
 * @param dropReason why it is {@link Stage#DROPPED}; {@code null} otherwise
 * @param restoredAt when the user last restored it; {@code null} when never
 */
public record PostingView(UUID id, String url, String applyUrl, String title, String company, String location,
		WorkMode workMode, String salaryText, Instant postedAt, Instant firstSeenAt, Stage stage, DropReason dropReason,
		Instant restoredAt) {

	public PostingView {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(title, "title");
		Objects.requireNonNull(company, "company");
		Objects.requireNonNull(firstSeenAt, "firstSeenAt");
		Objects.requireNonNull(stage, "stage");
	}

}

package com.jobhunt.sourcing;

import java.util.UUID;

/**
 * Pushed postings (AD-2): jobs the user pastes, and full descriptions the user attaches to preliminary postings
 * (CAP-11). Everything comes from what the user typed or pasted: nothing here makes an HTTP request, whatever the URL
 * (AD-9). A paste goes through the same dedupe and credit path as a collected posting (AD-15, AD-17), is credited to
 * source {@code paste}, and is exempt from the 24h rule (AD-4). Starting the targeted Run is the caller's: this only
 * stores, in one transaction.
 */
public interface PostingIntake {

	/** Longest URL accepted. */
	int MAX_URL = 2_000;

	/** Longest description accepted, as stored (after HTML tags are stripped). */
	int MAX_DESCRIPTION = 50_000;

	/** Longest title, company or location accepted. */
	int MAX_FIELD = 300;

	/** Longest salary text accepted. */
	int MAX_SALARY = 200;

	/**
	 * Stores a pasted job. Its identity is {@code (paste, external_id)}, the {@code external_id} being the SHA-256 of
	 * its normalized URL, or, when it has no URL, of its normalized company, title and description (AD-17). In this
	 * order:
	 * <ol>
	 * <li>already pasted: {@link IntakeOutcome#ALREADY_SEEN}; a description the posting lacks is attached;</li>
	 * <li>a duplicate on normalized company, title and location within 30 days (company and title only, newest first,
	 * when the paste names no location): a {@code paste} source row is credited
	 * to the canonical posting, which answers {@link IntakeOutcome#SEEN_EARLIER} when dropped,
	 * {@link IntakeOutcome#UPDATED} when it had no description (now attached) and is {@code NEW}, otherwise
	 * {@link IntakeOutcome#ALREADY_LISTED};</li>
	 * <li>otherwise a new canonical posting, {@code NEW}, first seen now: {@link IntakeOutcome#CREATED}.</li>
	 * </ol>
	 * @throws PastedPostingRejectedException when title, company or description is missing, or a field is invalid
	 * @throws PastedPostingConflictException when the same job was being pasted at the same moment and this paste
	 * could not be stored; trying again succeeds
	 */
	IntakeResult intake(PastedPosting pasted);

	/**
	 * Attaches the user's pasted full description to a {@link Stage#PRELIM_SCORED} posting that has none, moving it
	 * to {@link Stage#NEW} ({@link PostingStages#attachFullDescriptionIfPreliminary}). The description is normalized
	 * as a paste's is.
	 * @throws PastedPostingRejectedException when the description is blank or too long
	 */
	AttachOutcome attachDescription(UUID postingId, String description);

}

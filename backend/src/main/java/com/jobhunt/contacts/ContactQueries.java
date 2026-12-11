package com.jobhunt.contacts;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Read-only access to hiring contacts and referral candidates, for the views {@code inbox} composes (AD-18), for
 * {@code drafting}'s referral drafts and for {@code tracking}'s referral filter.
 */
public interface ContactQueries {

	/**
	 * The contact count and "not found" mark of each of {@code postingIds}. A posting with neither contacts nor a
	 * mark has no entry: read it as {@link ContactSummary#NONE}.
	 */
	Map<UUID, ContactSummary> summaries(Collection<UUID> postingIds);

	/** A posting's contacts and its "not found" mark; no contacts and no mark for an unknown id. */
	PostingContactsView ofPosting(UUID postingId);

	/**
	 * When the 90-day retention job last deleted the posting's contact details; empty when never. Other modules that
	 * keep contact-derived text (drafting's edited drafts) clear it from then on.
	 */
	Optional<Instant> purgedAt(UUID postingId);

	/**
	 * The LinkedIn People searches for a company, one for recruiters and HR and one for hiring and engineering
	 * managers, with the company name quoted and its legal form (Pvt, Ltd…) left out. Built from the name alone;
	 * nothing is fetched. None for a blank or {@code null} name.
	 */
	List<PeopleSearchLink> peopleSearchLinks(String company);

	/**
	 * The LinkedIn People searches for someone who could refer the user (CAP-6): "People you know there" (the quoted
	 * company name, limited to the user's 1st and 2nd degree network) and "Engineers there" (the quoted company name and
	 * engineering titles). Built from the name alone; nothing is fetched (AD-9). None for a blank or {@code null} name.
	 */
	List<PeopleSearchLink> referralSearchLinks(String company);

	/** A posting's referral candidates, oldest added first, and whether retention removed earlier ones. */
	PostingReferrals referrals(UUID postingId);

	/** One referral candidate; empty when there is none with that id (never added, or deleted). */
	Optional<ReferralCandidate> candidate(UUID candidateId);

	/** Those of {@code candidateIds} that still exist. */
	Set<UUID> existingCandidates(Collection<UUID> candidateIds);

	/**
	 * The {@link ReferralProgress} of each of {@code postingIds} that has referral candidates; a posting with none has
	 * no entry.
	 */
	Map<UUID, ReferralProgress> referralProgress(Collection<UUID> postingIds);

	/**
	 * The postings with a referral candidate in {@code progress}: for {@link ReferralProgress#REQUESTED}, one in
	 * {@code NOTE_SENT}, {@code CONNECTED} or {@code MESSAGE_SENT}; for {@link ReferralProgress#REFERRED}, one in
	 * {@code REFERRED}; for {@link ReferralProgress#PICKED} and {@link ReferralProgress#DECLINED}, one in that state.
	 * Another candidate of the posting may be further on.
	 */
	Set<UUID> postingsWithReferral(ReferralProgress progress);

}

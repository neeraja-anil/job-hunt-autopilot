package com.jobhunt.drafting;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

import com.jobhunt.contacts.ReferralCandidate;

/** Read-only access to referral drafts, for the views {@code inbox} composes (AD-18). */
public interface ReferralDraftQueries {

	/**
	 * The draft of each of {@code candidates} that has one, by candidate id, each greeting that candidate by their
	 * name as given. A candidate with no draft (its drafting failed) has no entry.
	 */
	Map<UUID, ReferralDraft> forCandidates(Collection<ReferralCandidate> candidates);

}

package com.jobhunt.contacts;

import java.util.List;

/**
 * A posting's referral candidates as the detail page shows them.
 * @param candidates oldest added first
 * @param removed retention deleted the posting's referral candidates 90 days after its last contact activity, and
 * nothing has happened since
 */
public record PostingReferrals(List<ReferralCandidate> candidates, boolean removed) {

	public PostingReferrals {
		candidates = List.copyOf(candidates);
	}

}

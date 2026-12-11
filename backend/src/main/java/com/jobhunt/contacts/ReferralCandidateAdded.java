package com.jobhunt.contacts;

import java.util.Objects;
import java.util.UUID;

/**
 * Published, inside the adding transaction, when the user adds a referral candidate. {@code drafting} listens, once
 * the transaction has committed, and drafts the candidate's connection note and follow-up message (AD-20: referral
 * drafts are made on demand, never by the pipeline). A notification only: nothing in {@code contacts} waits for it.
 */
public record ReferralCandidateAdded(UUID candidateId, UUID postingId) {

	public ReferralCandidateAdded {
		Objects.requireNonNull(candidateId, "candidateId");
		Objects.requireNonNull(postingId, "postingId");
	}

}

package com.jobhunt.drafting.referral;

import com.jobhunt.contacts.ReferralCandidateAdded;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Drafts a referral candidate's note and message as soon as the user has added it (AD-20: on demand, not a pipeline
 * stage): once the adding transaction has committed, still within the user's request, so the page they reload shows
 * the drafts. A failure is logged and leaves the candidate without a draft; the page then offers to draft it again.
 */
@Component
class ReferralDraftListener {

	private static final Logger log = LoggerFactory.getLogger(ReferralDraftListener.class);

	private final ReferralDrafter drafter;

	ReferralDraftListener(ReferralDrafter drafter) {
		this.drafter = drafter;
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	void candidateAdded(ReferralCandidateAdded added) {
		try {
			drafter.draft(added.candidateId());
		}
		catch (RuntimeException ex) {
			log.warn("Drafting the referral note and message of candidate {} failed; the user can draft them again",
					added.candidateId(), ex);
		}
	}

}

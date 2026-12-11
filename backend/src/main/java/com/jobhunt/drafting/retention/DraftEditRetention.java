package com.jobhunt.drafting.retention;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.jobhunt.contacts.ContactQueries;
import com.jobhunt.drafting.PostingDraft;
import com.jobhunt.drafting.ReferralDraft;
import com.jobhunt.drafting.referral.ReferralDraftStore;
import com.jobhunt.drafting.store.DraftStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Clears the user's edited subject and body of every draft whose posting's contact details the contacts retention job
 * has purged (90 days after their last activity; the user's DPDP decision, 2026-11-04), since an edit may name the
 * contact. An edit saved after the purge is kept. The generated text holds no name ({@code {first_name}} is filled at
 * read time) and is never changed.
 * <p>
 * It also clears the user's edited note and message of every referral draft whose candidate no longer exists: deleted
 * by the user, or by the contacts retention job with the posting's other contact details. A referral draft's generated
 * texts hold no name either. Each draft is its own transaction.
 */
@Service
public class DraftEditRetention {

	private static final Logger log = LoggerFactory.getLogger(DraftEditRetention.class);

	private final DraftStore store;

	private final ReferralDraftStore referrals;

	private final ContactQueries contacts;

	private final TransactionTemplate tx;

	DraftEditRetention(DraftStore store, ReferralDraftStore referrals, ContactQueries contacts,
			PlatformTransactionManager transactionManager) {
		this.store = store;
		this.referrals = referrals;
		this.contacts = contacts;
		this.tx = new TransactionTemplate(transactionManager);
	}

	/** @return the drafts (email and referral) whose edits were cleared */
	public int purge() {
		int cleared = 0;
		for (PostingDraft draft : store.edited()) {
			Optional<Instant> purgedAt = contacts.purgedAt(draft.postingId());
			if (purgedAt.isEmpty()) {
				continue;
			}
			Boolean done = tx.execute(status -> store.clearEditsSavedBy(draft.id(), purgedAt.get()));
			if (Boolean.TRUE.equals(done)) {
				cleared++;
			}
		}
		int referralsCleared = purgeReferralEdits();
		log.info("Draft retention: edits of {} draft(s) cleared after their contacts were purged, and of {} referral"
				+ " draft(s) whose candidate was deleted", cleared, referralsCleared);
		return cleared + referralsCleared;
	}

	/** Clears the edits of referral drafts whose candidate is gone; @return how many */
	int purgeReferralEdits() {
		List<ReferralDraft> edited = referrals.edited();
		if (edited.isEmpty()) {
			return 0;
		}
		Set<UUID> existing = contacts.existingCandidates(edited.stream().map(ReferralDraft::candidateId).toList());
		int cleared = 0;
		for (ReferralDraft draft : edited) {
			if (existing.contains(draft.candidateId())) {
				continue;
			}
			// A candidate is never re-created with the same id, so a deleted one stays deleted.
			Boolean done = tx.execute(status -> referrals.clearEdits(draft.id()));
			if (Boolean.TRUE.equals(done)) {
				cleared++;
			}
		}
		return cleared;
	}

}

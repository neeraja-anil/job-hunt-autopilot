package com.jobhunt.drafting.referral;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.jobhunt.contacts.ReferralCandidate;
import com.jobhunt.drafting.ReferralDraft;
import com.jobhunt.drafting.ReferralDraftQueries;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link ReferralDraftQueries} on the referral draft store; joins the caller's read transaction. */
@Service
class ReferralDraftQueryService implements ReferralDraftQueries {

	private final ReferralDraftStore store;

	ReferralDraftQueryService(ReferralDraftStore store) {
		this.store = store;
	}

	@Override
	@Transactional(readOnly = true)
	public Map<UUID, ReferralDraft> forCandidates(Collection<ReferralCandidate> candidates) {
		Map<UUID, ReferralCandidate> byId = candidates.stream()
			.filter(Objects::nonNull)
			.collect(Collectors.toMap(ReferralCandidate::id, Function.identity(), (first, second) -> first));
		Map<UUID, ReferralDraft> drafts = new HashMap<>();
		for (ReferralDraft stored : store.forCandidates(byId.keySet())) {
			drafts.put(stored.candidateId(), ReferralReading.render(stored, byId.get(stored.candidateId()).name()));
		}
		return drafts;
	}

}

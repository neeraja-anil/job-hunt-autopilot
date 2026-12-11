package com.jobhunt.contacts.query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.jobhunt.contacts.ContactQueries;
import com.jobhunt.contacts.ContactSummary;
import com.jobhunt.contacts.PeopleSearchLink;
import com.jobhunt.contacts.PostingContactsView;
import com.jobhunt.contacts.PostingReferrals;
import com.jobhunt.contacts.ReferralCandidate;
import com.jobhunt.contacts.ReferralProgress;
import com.jobhunt.contacts.ReferralState;
import com.jobhunt.contacts.store.ContactStore;
import com.jobhunt.contacts.store.ReferralCandidateStore;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link ContactQueries} on the contacts store; joins the caller's read transaction, so one view reads one snapshot. */
@Service
class ContactQueryService implements ContactQueries {

	private final ContactStore store;

	private final ReferralCandidateStore candidates;

	ContactQueryService(ContactStore store, ReferralCandidateStore candidates) {
		this.store = store;
		this.candidates = candidates;
	}

	@Override
	@Transactional(readOnly = true)
	public Map<UUID, ContactSummary> summaries(Collection<UUID> postingIds) {
		return store.summaries(postingIds.stream().filter(Objects::nonNull).toList());
	}

	@Override
	@Transactional(readOnly = true)
	public PostingContactsView ofPosting(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		return new PostingContactsView(store.forPosting(postingId), store.notFound(postingId),
				store.purged(postingId));
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Instant> purgedAt(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		return Optional.ofNullable(store.purgedAt(postingId));
	}

	@Override
	public List<PeopleSearchLink> peopleSearchLinks(String company) {
		return PeopleSearchLinks.forCompany(company);
	}

	@Override
	public List<PeopleSearchLink> referralSearchLinks(String company) {
		return PeopleSearchLinks.referralsAt(company);
	}

	@Override
	@Transactional(readOnly = true)
	public PostingReferrals referrals(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		List<ReferralCandidate> found = candidates.forPosting(postingId);
		return new PostingReferrals(found, found.isEmpty() && store.candidatesPurged(postingId));
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<ReferralCandidate> candidate(UUID candidateId) {
		Objects.requireNonNull(candidateId, "candidateId");
		return candidates.find(candidateId);
	}

	@Override
	@Transactional(readOnly = true)
	public Set<UUID> existingCandidates(Collection<UUID> candidateIds) {
		return candidates.existing(candidateIds.stream().filter(Objects::nonNull).toList());
	}

	@Override
	@Transactional(readOnly = true)
	public Map<UUID, ReferralProgress> referralProgress(Collection<UUID> postingIds) {
		return candidates.progress(postingIds.stream().filter(Objects::nonNull).toList());
	}

	@Override
	@Transactional(readOnly = true)
	public Set<UUID> postingsWithReferral(ReferralProgress progress) {
		Objects.requireNonNull(progress, "progress");
		Set<ReferralState> states = switch (progress) {
			case REQUESTED -> EnumSet.of(ReferralState.NOTE_SENT, ReferralState.CONNECTED, ReferralState.MESSAGE_SENT);
			case REFERRED -> EnumSet.of(ReferralState.REFERRED);
			case PICKED -> EnumSet.of(ReferralState.PICKED);
			case DECLINED -> EnumSet.of(ReferralState.DECLINED);
		};
		return candidates.postingsInStates(states);
	}

}

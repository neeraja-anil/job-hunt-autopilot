package com.jobhunt.contacts.user;

import java.time.Clock;
import java.util.Objects;
import java.util.UUID;

import com.jobhunt.contacts.ReferralCandidate;
import com.jobhunt.contacts.ReferralCandidateAdded;
import com.jobhunt.contacts.ReferralState;
import com.jobhunt.contacts.store.ReferralCandidateStore;
import com.jobhunt.sourcing.PostingQueries;
import com.jobhunt.sourcing.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The user's referral candidate writes (CAP-6, AD-20): add, edit, delete and set the state. Allowed only while the
 * posting is qualifying or applied; every write counts as contact activity. Adding one publishes
 * {@link ReferralCandidateAdded}, on which {@code drafting} drafts its note and message once this transaction commits.
 * The state never changes an application's status: the user sets that in the tracker.
 */
@Service
class ReferralCandidateService {

	private static final Logger log = LoggerFactory.getLogger(ReferralCandidateService.class);

	private final ReferralCandidateStore store;

	private final PostingQueries postings;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	ReferralCandidateService(ReferralCandidateStore store, PostingQueries postings, ApplicationEventPublisher events,
			Clock clock) {
		this.store = store;
		this.postings = postings;
		this.events = events;
		this.clock = clock;
	}

	@Transactional
	ReferralCandidate add(UUID postingId, ReferralCandidateRequest request) {
		requireOpen(postingId);
		ReferralCandidate candidate = store.insert(postingId, ReferralInput.fields(request), clock.instant());
		events.publishEvent(new ReferralCandidateAdded(candidate.id(), postingId));
		log.info("Posting {}: user added referral candidate {}", postingId, candidate.id());
		return candidate;
	}

	@Transactional
	ReferralCandidate edit(UUID candidateId, ReferralCandidateRequest request) {
		ReferralCandidate candidate = find(candidateId);
		requireOpen(candidate.postingId());
		ReferralCandidate edited = store.update(candidateId, ReferralInput.fields(request), clock.instant())
			.orElseThrow(() -> notFound(candidateId));
		log.info("Posting {}: user edited referral candidate {}", candidate.postingId(), candidateId);
		return edited;
	}

	@Transactional
	ReferralCandidate setState(UUID candidateId, ReferralStateRequest request) {
		if (request == null || request.state() == null) {
			throw new ContactInput.InvalidContactException("Give the state: one of PICKED, NOTE_SENT, CONNECTED,"
					+ " MESSAGE_SENT, REFERRED or DECLINED.");
		}
		ReferralState state = request.state();
		ReferralCandidate candidate = find(candidateId);
		requireOpen(candidate.postingId());
		ReferralCandidate set = store.setState(candidateId, state, clock.instant())
			.orElseThrow(() -> notFound(candidateId));
		log.info("Posting {}: referral candidate {} {} -> {}", candidate.postingId(), candidateId, candidate.state(),
				state);
		return set;
	}

	@Transactional
	void delete(UUID candidateId) {
		ReferralCandidate candidate = find(candidateId);
		requireOpen(candidate.postingId());
		if (!store.delete(candidateId, clock.instant())) {
			throw notFound(candidateId);
		}
		log.info("Posting {}: user deleted referral candidate {}", candidate.postingId(), candidateId);
	}

	private ReferralCandidate find(UUID candidateId) {
		Objects.requireNonNull(candidateId, "candidateId");
		return store.find(candidateId).orElseThrow(() -> notFound(candidateId));
	}

	/** 404 for an unknown posting; 409 unless it is qualifying or applied. */
	private void requireOpen(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		Stage stage = postings.stageOf(postingId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No posting with id " + postingId));
		if (!stage.qualifying() && stage != Stage.APPLIED) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"Referral candidates can be changed only on a qualifying or applied posting; this one is " + stage
							+ ".");
		}
	}

	private static ResponseStatusException notFound(UUID candidateId) {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "No referral candidate with id " + candidateId);
	}

}

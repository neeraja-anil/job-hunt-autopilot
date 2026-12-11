package com.jobhunt.drafting.referral;

import java.time.Clock;
import java.util.Objects;
import java.util.UUID;

import com.jobhunt.contacts.ContactQueries;
import com.jobhunt.contacts.ReferralCandidate;
import com.jobhunt.drafting.ReferralDraft;
import com.jobhunt.drafting.template.ReferralNotes;
import com.jobhunt.sourcing.PostingQueries;
import com.jobhunt.sourcing.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The user's referral draft writes (CAP-6): draft again, save edits beside the generated texts (which never change),
 * or reset to them. A saved note or message equal to the generated one (as read, greeting filled) is stored as no
 * edit. An edited note longer than {@value #MAX_NOTE} characters, LinkedIn's limit, is refused. Allowed only while the
 * candidate exists and its posting is qualifying or applied, as for the candidate itself.
 */
@Service
class ReferralDraftEdits {

	static final int MAX_NOTE = ReferralNotes.MAX;

	static final int MAX_MESSAGE = 20_000;

	private static final Logger log = LoggerFactory.getLogger(ReferralDraftEdits.class);

	private final ReferralDraftStore store;

	private final ReferralDrafter drafter;

	private final ContactQueries contacts;

	private final PostingQueries postings;

	private final Clock clock;

	ReferralDraftEdits(ReferralDraftStore store, ReferralDrafter drafter, ContactQueries contacts,
			PostingQueries postings, Clock clock) {
		this.store = store;
		this.drafter = drafter;
		this.contacts = contacts;
		this.postings = postings;
		this.clock = clock;
	}

	/** Drafts the note and message again, from the profile and posting as they are now; the edits are dropped. */
	ReferralDraftView regenerate(UUID candidateId) {
		requireOpen(candidate(candidateId));
		return ReferralDraftView.of(drafter.draft(candidateId));
	}

	@Transactional
	ReferralDraftView save(UUID candidateId, ReferralDraftEditRequest request) {
		ReferralCandidate candidate = candidate(candidateId);
		requireOpen(candidate);
		ReferralDraft draft = current(candidate);
		String note = request == null || request.note() == null ? "" : request.note().replace("\r\n", "\n").strip();
		String message = request == null || request.message() == null ? ""
				: request.message().replace("\r\n", "\n").stripTrailing();
		if (note.isEmpty() || message.isBlank()) {
			throw new InvalidReferralDraftException("The note and the message are both required.");
		}
		boolean generatedNote = note.equals(draft.generatedNote());
		boolean generatedMessage = message.equals(draft.generatedMessage());
		if (!generatedNote && note.length() > MAX_NOTE) {
			throw new InvalidReferralDraftException("The note is " + note.length() + " characters; LinkedIn takes at most "
					+ MAX_NOTE + ".");
		}
		if (!generatedMessage && message.length() > MAX_MESSAGE) {
			throw new InvalidReferralDraftException("The message is longer than " + MAX_MESSAGE + " characters.");
		}
		store.updateEdits(candidateId, generatedNote ? null : note, generatedMessage ? null : message, clock.instant());
		log.info("Referral draft of candidate {} edited", candidateId);
		return ReferralDraftView.of(current(candidate));
	}

	@Transactional
	ReferralDraftView reset(UUID candidateId) {
		ReferralCandidate candidate = candidate(candidateId);
		requireOpen(candidate);
		current(candidate);
		store.updateEdits(candidateId, null, null, clock.instant());
		log.info("Referral draft of candidate {} reset to the generated text", candidateId);
		return ReferralDraftView.of(current(candidate));
	}

	private ReferralCandidate candidate(UUID candidateId) {
		Objects.requireNonNull(candidateId, "candidateId");
		return contacts.candidate(candidateId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
					"No referral candidate with id " + candidateId));
	}

	/** The candidate's draft as read; 404 when it has none (drafting failed: draft it again). */
	private ReferralDraft current(ReferralCandidate candidate) {
		return store.forCandidate(candidate.id())
			.map(stored -> ReferralReading.render(stored, candidate.name()))
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
					"Referral candidate " + candidate.id() + " has no draft; draft it first."));
	}

	private void requireOpen(ReferralCandidate candidate) {
		Stage stage = postings.stageOf(candidate.postingId())
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
					"No posting with id " + candidate.postingId()));
		if (!stage.qualifying() && stage != Stage.APPLIED) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"Referral drafts can be changed only on a qualifying or applied posting; this one is " + stage + ".");
		}
	}

	static final class InvalidReferralDraftException extends RuntimeException {

		InvalidReferralDraftException(String message) {
			super(message);
		}

	}

}

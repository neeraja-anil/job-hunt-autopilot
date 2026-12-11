package com.jobhunt.sourcing.posting;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.sourcing.PostingClaims;
import com.jobhunt.sourcing.PostingForContacts;
import com.jobhunt.sourcing.PostingForDrafting;
import com.jobhunt.sourcing.PostingForScoring;
import com.jobhunt.sourcing.PublishedPostingContact;
import com.jobhunt.sourcing.Stage;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** {@link PostingClaims} on {@code sourcing_posting}; the claim is {@code SELECT … FOR UPDATE SKIP LOCKED}. */
@Service
class PostingClaimService implements PostingClaims {

	private final PostingRepository postings;

	private final PostingContactRepository contacts;

	PostingClaimService(PostingRepository postings, PostingContactRepository contacts) {
		this.postings = postings;
		this.contacts = contacts;
	}

	@Override
	@Transactional(readOnly = true)
	public List<UUID> newPostingIds(int limit) {
		return idsInStage(Stage.NEW, limit);
	}

	@Override
	@Transactional(readOnly = true)
	public List<UUID> newPostingIds(Collection<UUID> among) {
		return idsInStageAmong(Stage.NEW, among);
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<PostingForScoring> claimNew(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		return postings.lockIfNew(postingId)
			.map(posting -> new PostingForScoring(posting.id(), posting.title(), posting.company(), posting.location(),
					posting.workMode(), posting.locationRestrictions(), posting.description(), posting.salaryText(),
					posting.attempts(), posting.restoredAt()));
	}

	@Override
	@Transactional(readOnly = true)
	public List<UUID> scoredPostingIds(int limit) {
		return idsInStage(Stage.SCORED, limit);
	}

	@Override
	@Transactional(readOnly = true)
	public List<UUID> scoredPostingIds(Collection<UUID> among) {
		return idsInStageAmong(Stage.SCORED, among);
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<PostingForContacts> claimScored(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		return postings.lockIfScored(postingId).map(posting -> {
			List<PublishedPostingContact> published = contacts.findByPostingId(posting.id())
				.stream()
				.sorted(PostingContact.ORDER)
				.map(contact -> new PublishedPostingContact(contact.sourceName(), contact.kind(), contact.value()))
				.toList();
			return new PostingForContacts(posting.id(), posting.company(), posting.description(), posting.attempts(),
					published);
		});
	}

	@Override
	@Transactional(readOnly = true)
	public List<UUID> contactsReadyPostingIds(int limit) {
		return idsInStage(Stage.CONTACTS_READY, limit);
	}

	@Override
	@Transactional(readOnly = true)
	public List<UUID> contactsReadyPostingIds(Collection<UUID> among) {
		return idsInStageAmong(Stage.CONTACTS_READY, among);
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<PostingForDrafting> claimContactsReady(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		return postings.lockIfContactsReady(postingId)
			.map(posting -> new PostingForDrafting(posting.id(), posting.title(), posting.company(), posting.location(),
					posting.workMode(), posting.description(), posting.attempts()));
	}

	private List<UUID> idsInStage(Stage stage, int limit) {
		if (limit <= 0) {
			throw new IllegalArgumentException("limit must be positive: " + limit);
		}
		return postings.idsInStage(stage, Limit.of(limit));
	}

	private List<UUID> idsInStageAmong(Stage stage, Collection<UUID> among) {
		List<UUID> ids = among.stream().filter(Objects::nonNull).distinct().toList();
		return ids.isEmpty() ? List.of() : postings.idsInStageAmong(stage, ids);
	}

}

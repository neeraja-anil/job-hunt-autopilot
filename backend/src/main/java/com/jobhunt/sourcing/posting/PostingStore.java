package com.jobhunt.sourcing.posting;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.sourcing.PastedPostingRejectedException;
import com.jobhunt.sourcing.PostingStages;
import com.jobhunt.sourcing.source.NormalizedPosting;
import com.jobhunt.sourcing.source.PublishedContact;

import org.springframework.stereotype.Component;

/**
 * The store-side rules every posting goes through, whether a source collected it ({@link PostingCollectionService})
 * or the user pasted it ({@link PostingIntakeService}): identity, dedupe and credit (AD-15, AD-17). Joins the caller's
 * transaction; the caller decides eligibility.
 */
@Component
class PostingStore {

	/** Duplicates are matched against canonical postings first seen in this window (AD-17). */
	static final Duration DEDUPE_WINDOW = Duration.ofDays(30);

	private final PostingRepository postings;

	private final PostingSourceRepository postingSources;

	private final PostingContactRepository postingContacts;

	private final PostingStages stages;

	PostingStore(PostingRepository postings, PostingSourceRepository postingSources,
			PostingContactRepository postingContacts, PostingStages stages) {
		this.postings = postings;
		this.postingSources = postingSources;
		this.postingContacts = postingContacts;
		this.stages = stages;
	}

	/** Whether this source's job, {@code (source_name, external_id)}, is stored already. */
	boolean alreadySeen(NormalizedPosting posting) {
		return postingSources.existsBySourceNameAndExternalId(posting.sourceName(), posting.externalId());
	}

	/** The posting this source's job is credited to; empty when it is not stored. */
	Optional<UUID> postingOf(String sourceName, String externalId) {
		return postingSources.findFirstBySourceNameAndExternalId(sourceName, externalId).map(PostingSource::postingId);
	}

	/**
	 * The posting the user pasted with this source job's URL, for a collected posting: the paste's identity is the
	 * SHA-256 of its normalized URL (AD-17), and a LinkedIn or Indeed link normalizes to the job's one URL, however it
	 * was written. Empty for a paste, a posting with no URL or one whose URL was never pasted.
	 */
	Optional<Posting> pastedTwin(NormalizedPosting posting) {
		if (NormalizedPosting.PASTE.equals(posting.sourceName()) || posting.url() == null) {
			return Optional.empty();
		}
		String identity;
		try {
			String checked = PastedUrl.checked(posting.url());
			if (checked == null) {
				return Optional.empty();
			}
			identity = PostingIntakeService.sha256(PastedUrl.normalized(checked));
		}
		catch (PastedPostingRejectedException ex) {
			return Optional.empty();
		}
		return postingOf(NormalizedPosting.PASTE, identity).flatMap(postings::findById);
	}

	/**
	 * The canonical posting of a job: matched on normalized company, title and location against postings first seen
	 * in the last 30 days, the earliest first seen winning (AD-17). A posting with no location (a paste that names none)
	 * is matched on company and title alone, the newest first seen winning.
	 */
	Optional<Posting> canonicalFor(NormalizedPosting posting, Instant now) {
		if (posting.location().isBlank()) {
			// Only a paste may name no location: it matches the newest posting of that company and title.
			return postings
				.findFirstByNormalizedCompanyAndNormalizedTitleAndFirstSeenAtGreaterThanEqualOrderByFirstSeenAtDescIdAsc(
						Normalization.company(posting.company()), Normalization.title(posting.title()),
						now.minus(DEDUPE_WINDOW));
		}
		return postings
			.findFirstByNormalizedCompanyAndNormalizedTitleAndNormalizedLocationAndFirstSeenAtGreaterThanEqualOrderByFirstSeenAtAscIdAsc(
					Normalization.company(posting.company()), Normalization.title(posting.title()),
					Normalization.location(posting.location(), posting.locationRestrictions()),
					now.minus(DEDUPE_WINDOW));
	}

	/**
	 * Credits a duplicate to the canonical posting, as one more source row, with its published contacts. Its stage is
	 * unchanged, unless the duplicate brings the full description the canonical posting lacks (AD-17).
	 * @return whether the duplicate's description was attached to the canonical posting
	 */
	boolean credit(Posting canonical, NormalizedPosting duplicate, Instant now) {
		postingSources.save(new PostingSource(canonical.id(), duplicate, now));
		saveContacts(canonical.id(), duplicate, now);
		if (duplicate.description() != null && canonical.description() == null) {
			return stages.attachFullDescription(canonical.id(), duplicate.description());
		}
		return false;
	}

	/**
	 * Stores a new canonical posting first seen {@code now}, with its source row and published contacts:
	 * {@code NEW} when eligible, otherwise {@code DROPPED(STALE)}.
	 */
	Posting insert(NormalizedPosting posting, Instant now, boolean eligible) {
		Posting stored = postings.save(new Posting(posting, now, eligible));
		postingSources.save(new PostingSource(stored.id(), posting, now));
		saveContacts(stored.id(), posting, now);
		return stored;
	}

	void flush() {
		postings.flush();
	}

	/** Stores the posting's published contacts against {@code postingId}, skipping any already stored for it. */
	private void saveContacts(UUID postingId, NormalizedPosting posting, Instant now) {
		for (PublishedContact contact : posting.publishedContacts()) {
			if (!postingContacts.existsByPostingIdAndKindAndContactValue(postingId, contact.kind(), contact.value())) {
				postingContacts.save(new PostingContact(postingId, posting.sourceName(), contact, now));
			}
		}
	}

}

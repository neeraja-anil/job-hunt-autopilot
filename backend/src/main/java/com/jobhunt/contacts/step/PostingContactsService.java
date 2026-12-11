package com.jobhunt.contacts.step;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import com.jobhunt.contacts.Contact;
import com.jobhunt.contacts.ContactOrigin;
import com.jobhunt.contacts.ContactsAttempt;
import com.jobhunt.contacts.ContactsReport;
import com.jobhunt.contacts.PostingContacts;
import com.jobhunt.contacts.extract.ContactExtractor;
import com.jobhunt.contacts.extract.FoundContact;
import com.jobhunt.contacts.store.ContactFields;
import com.jobhunt.contacts.store.ContactStore;
import com.jobhunt.sourcing.ContactKind;
import com.jobhunt.sourcing.PostingClaims;
import com.jobhunt.sourcing.PostingForContacts;
import com.jobhunt.sourcing.PostingQueries;
import com.jobhunt.sourcing.PostingStages;
import com.jobhunt.sourcing.PostingStages.RecordedFailure;
import com.jobhunt.sourcing.PublishedPostingContact;
import com.jobhunt.sourcing.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link PostingContacts}. Each posting is one transaction: claim ({@code FOR UPDATE SKIP LOCKED}), the contacts its
 * sources published, then those {@link ContactExtractor} finds in the description, each skipped when the posting
 * already has that value in any origin or the user removed it from a published or extracted contact, then
 * {@code SCORED -> CONTACTS_READY} by compare-and-set. Recording any contact clears the user's "not found". The contacts and the
 * stage commit together or not at all. A failure is recorded afterwards, in a transaction of its own.
 */
@Service
class PostingContactsService implements PostingContacts {

	/** At most this many {@code SCORED} postings are considered by one full Run's contacts step. */
	static final int MAX_CANDIDATES = 10_000;

	private static final Logger log = LoggerFactory.getLogger(PostingContactsService.class);

	private final PostingClaims claims;

	private final PostingStages stages;

	private final PostingQueries postings;

	private final ContactStore store;

	private final Clock clock;

	private final TransactionTemplate tx;

	PostingContactsService(PostingClaims claims, PostingStages stages, PostingQueries postings, ContactStore store,
			Clock clock, PlatformTransactionManager transactionManager) {
		this.claims = claims;
		this.stages = stages;
		this.postings = postings;
		this.store = store;
		this.clock = clock;
		this.tx = new TransactionTemplate(transactionManager);
	}

	@Override
	public ContactsReport recordAllScored(Consumer<ContactsAttempt> onAttempt) {
		return record(claims.scoredPostingIds(MAX_CANDIDATES), onAttempt);
	}

	@Override
	public ContactsReport recordScored(Collection<UUID> postingIds, Consumer<ContactsAttempt> onAttempt) {
		return record(claims.scoredPostingIds(postingIds), onAttempt);
	}

	private ContactsReport record(List<UUID> candidates, Consumer<ContactsAttempt> onAttempt) {
		Objects.requireNonNull(onAttempt, "onAttempt");
		int attempts = 0;
		int failed = 0;
		int recorded = 0;
		for (UUID candidate : candidates) {
			Optional<ContactsAttempt> attempt = recordOne(candidate);
			if (attempt.isEmpty()) {
				continue;
			}
			ContactsAttempt done = attempt.get();
			attempts++;
			if (done.failed()) {
				failed++;
			}
			recorded += done.published() + done.extracted();
			onAttempt.accept(done);
		}
		ContactsReport report = new ContactsReport(attempts, failed, recorded);
		log.info("Contacts: {} candidate(s), {}", candidates.size(), report);
		return report;
	}

	/** One posting's attempt; empty when it was not claimable (no longer {@code SCORED}, or locked by another Run). */
	private Optional<ContactsAttempt> recordOne(UUID postingId) {
		Instant started = now();
		try {
			return tx.execute(status -> claims.claimScored(postingId).map(posting -> recordClaimed(posting, started)));
		}
		catch (RuntimeException ex) {
			// The posting's transaction rolled back: no contacts, stage unchanged. Record the failed attempt anew.
			String error = "Recording contacts failed: " + message(ex);
			log.warn("Posting {} contacts rolled back", postingId, ex);
			Stage after = recordFailure(postingId, error);
			return Optional.of(new ContactsAttempt(postingId, Stage.SCORED, after, 0, 0, error, started, now()));
		}
	}

	private ContactsAttempt recordClaimed(PostingForContacts posting, Instant started) {
		Instant now = now();
		// The values the user removed from a published or extracted contact are never recorded again.
		Set<String> recorded = new HashSet<>(store.suppressedKeys(posting.id()));
		for (Contact existing : store.forPosting(posting.id())) {
			if (existing.email() != null) {
				recorded.add(FoundContact.key(ContactKind.EMAIL, existing.email()));
			}
			if (existing.phone() != null) {
				recorded.add(FoundContact.key(ContactKind.PHONE, existing.phone()));
			}
		}
		int published = 0;
		for (PublishedPostingContact contact : posting.publishedContacts()) {
			if (recorded.add(FoundContact.key(contact.kind(), contact.value()))) {
				store.insert(posting.id(), ContactOrigin.PUBLISHED, contact.sourceName(),
						fields(contact.kind(), contact.value()), now);
				published++;
			}
		}
		int extracted = 0;
		for (FoundContact contact : ContactExtractor.extract(posting.description())) {
			if (recorded.add(contact.key())) {
				store.insert(posting.id(), ContactOrigin.EXTRACTED, null, fields(contact.kind(), contact.value()), now);
				extracted++;
			}
		}
		if (published + extracted > 0) {
			// A contact now exists, so "not found" no longer holds.
			store.clearNotFound(posting.id());
		}
		if (!stages.advanceStage(posting.id(), Stage.SCORED, Stage.CONTACTS_READY)) {
			throw new IllegalStateException("claimed posting " + posting.id() + " left SCORED before its contacts");
		}
		log.debug("Posting {}: {} published and {} extracted contact(s) recorded", posting.id(), published, extracted);
		return new ContactsAttempt(posting.id(), Stage.SCORED, Stage.CONTACTS_READY, published, extracted, null, started,
				now());
	}

	private static ContactFields fields(ContactKind kind, String value) {
		return kind == ContactKind.EMAIL ? ContactFields.email(value) : ContactFields.phone(value);
	}

	private Stage recordFailure(UUID postingId, String error) {
		try {
			return tx.execute(status -> stages.recordFailure(postingId, Stage.SCORED, error))
				.map(RecordedFailure::stage)
				// No longer SCORED (the user dismissed it meanwhile, say): the step row shows where it is.
				.orElseGet(() -> postings.stageOf(postingId).orElse(Stage.SCORED));
		}
		catch (RuntimeException ex) {
			log.error("Posting {}: recording the failed attempt failed too", postingId, ex);
			return Stage.SCORED;
		}
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	private static String message(Throwable ex) {
		String message = ex.getMessage();
		return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
	}

}

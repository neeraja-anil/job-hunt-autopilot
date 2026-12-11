package com.jobhunt.contacts.retention;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.jobhunt.contacts.extract.ContactExtractor;
import com.jobhunt.contacts.store.ContactStore;
import com.jobhunt.sourcing.PostingDescriptions;
import com.jobhunt.sourcing.PublishedContacts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Deletes contact details 90 days after the last activity (the user's DPDP decision, 2026-11-04). The scheduler calls
 * {@link #purge()} daily, when {@code jobhunt.scheduler.enabled} is true.
 * <ul>
 * <li><b>A posting with contact activity</b> (a contact recorded, added, edited or deleted, or "not found" set), once
 * its last activity is more than 90 days old: every {@code contacts} contact and referral candidate of it (a
 * candidate added, edited, deleted or set to a state is activity too) and the values the user removed,
 * the contacts its sources published (kept by {@code sourcing}), and the emails and phones in its description, which
 * become {@value ContactExtractor#REDACTED}. It is then marked purged, and is due again only after new activity.
 * "Not found" and the posting itself are kept.</li>
 * <li><b>A posting with no recent activity</b> (none at all, as for a dropped or preliminary posting, or none in 90
 * days): its published contacts first seen more than 90 days ago, with the same redaction of its description.</li>
 * <li><b>Any posting first seen more than 90 days ago</b> with no contact activity in the last 90 days: the emails and
 * phones in its description are redacted, once ({@code sourcing} records when).</li>
 * </ul>
 * Each posting is one transaction; a posting that fails is logged and the next one is purged.
 */
@Component
public class ContactRetention {

	/** Details are kept while the last activity is at most this old. */
	static final Duration KEEP = Duration.ofDays(90);

	private static final Logger log = LoggerFactory.getLogger(ContactRetention.class);

	private final ContactStore store;

	private final PublishedContacts published;

	private final PostingDescriptions descriptions;

	private final Clock clock;

	private final TransactionTemplate tx;

	ContactRetention(ContactStore store, PublishedContacts published, PostingDescriptions descriptions, Clock clock,
			PlatformTransactionManager transactionManager) {
		this.store = store;
		this.published = published;
		this.descriptions = descriptions;
		this.clock = clock;
		this.tx = new TransactionTemplate(transactionManager);
	}

	/**
	 * Deletes every contact detail past retention.
	 * @return the contacts (and referral candidates) deleted, from both modules
	 */
	public int purge() {
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		Instant cutoff = cutoff(now);
		int deleted = 0;
		int failed = 0;
		List<UUID> active = store.duePurge(cutoff);
		for (UUID postingId : active) {
			try {
				deleted += purgePosting(postingId, cutoff, now);
			}
			catch (RuntimeException ex) {
				failed++;
				log.warn("Contact retention: purging posting {} failed; it is retried at the next purge", postingId, ex);
			}
		}
		List<UUID> publishedOnly = published.postingsWithPublishedContactsFirstSeenBefore(cutoff);
		for (UUID postingId : publishedOnly) {
			try {
				deleted += purgePublished(postingId, cutoff);
			}
			catch (RuntimeException ex) {
				failed++;
				log.warn("Contact retention: purging published contacts of posting {} failed", postingId, ex);
			}
		}
		List<UUID> unredacted = descriptions.unredactedFirstSeenBefore(cutoff);
		int redacted = 0;
		for (UUID postingId : unredacted) {
			try {
				redacted += redactOld(postingId, cutoff) ? 1 : 0;
			}
			catch (RuntimeException ex) {
				failed++;
				log.warn("Contact retention: redacting the description of posting {} failed", postingId, ex);
			}
		}
		log.info("Contact retention: deleted {} contact(s) over {} posting(s) last active and {} with old published"
				+ " contacts, and redacted {} old description(s), older than {} days; {} failed", deleted, active.size(),
				publishedOnly.size(), redacted, KEEP.toDays(), failed);
		return deleted;
	}

	/**
	 * Purges one posting with contact activity, after locking its state row and checking again that the purge is due,
	 * so activity between the selection and now (a contact just added) keeps it whole.
	 * @return the contacts deleted; 0 when the purge was no longer due
	 */
	int purgePosting(UUID postingId, Instant cutoff, Instant now) {
		Integer deleted = tx.execute(status -> {
			if (!store.lockIfDuePurge(postingId, cutoff)) {
				return 0;
			}
			int count = store.purge(postingId, now) + published.deletePublishedContacts(postingId);
			descriptions.redactDescription(postingId, ContactExtractor::redact);
			return count;
		});
		return deleted == null ? 0 : deleted;
	}

	/**
	 * Deletes a posting's published contacts first seen before {@code cutoff}, unless it has had contact activity
	 * since: those details are kept with the rest of its contacts.
	 */
	int purgePublished(UUID postingId, Instant cutoff) {
		Integer deleted = tx.execute(status -> {
			if (store.lockActiveSince(postingId, cutoff)) {
				return 0;
			}
			int count = published.deletePublishedContactsFirstSeenBefore(postingId, cutoff);
			if (count > 0) {
				descriptions.redactDescription(postingId, ContactExtractor::redact);
			}
			return count;
		});
		return deleted == null ? 0 : deleted;
	}

	/**
	 * Redacts the description of a posting first seen before {@code cutoff}, once, unless it has had contact activity
	 * since: its state row (when it has one) and then its posting row are locked and both checked again.
	 * @return {@code true} if it was redacted now
	 */
	boolean redactOld(UUID postingId, Instant cutoff) {
		return Boolean.TRUE.equals(tx.execute(status -> !store.lockActiveSince(postingId, cutoff)
				&& descriptions.redactIfUnredactedFirstSeenBefore(postingId, cutoff, ContactExtractor::redact)));
	}

	static Instant cutoff(Instant now) {
		return now.minus(KEEP);
	}

}

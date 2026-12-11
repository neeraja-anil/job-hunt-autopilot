package com.jobhunt.drafting.user;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.jobhunt.contacts.Contact;
import com.jobhunt.contacts.ContactQueries;
import com.jobhunt.drafting.DraftCompose;
import com.jobhunt.drafting.DraftQueries;
import com.jobhunt.drafting.PostingDraft;
import com.jobhunt.drafting.store.DraftStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link DraftCompose} and {@link DraftQueries} on the draft store; joins the caller's transaction, so one request
 * reads one snapshot. Drafts are read with their greeting filled ({@link DraftReading}); the recipient is the posting's
 * first contact with an email, read now.
 */
@Service
class DraftComposeService implements DraftCompose, DraftQueries {

	private static final Logger log = LoggerFactory.getLogger(DraftComposeService.class);

	private final DraftStore store;

	private final ContactQueries contacts;

	private final DraftReading reading;

	DraftComposeService(DraftStore store, ContactQueries contacts, DraftReading reading) {
		this.store = store;
		this.contacts = contacts;
		this.reading = reading;
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Compose> compose(UUID draftId) {
		Objects.requireNonNull(draftId, "draftId");
		return store.find(draftId).map(reading::render).map(draft -> {
			String to = contacts.ofPosting(draft.postingId())
				.contacts()
				.stream()
				.map(Contact::email)
				.filter(email -> email != null && !email.isBlank())
				.findFirst()
				.orElse(null);
			ComposeUrls.Link link = ComposeUrls.of(to, draft.subject(), draft.body());
			return new Compose(draft.id(), draft.postingId(), to, draft.subject(), draft.body(), link.url(),
					link.copyBody());
		});
	}

	@Override
	@Transactional
	public void markSent(UUID draftId, boolean sent) {
		Objects.requireNonNull(draftId, "draftId");
		if (store.setSent(draftId, sent)) {
			log.info("Draft {} {}", draftId, sent ? "sent: edits locked" : "no longer sent: edits unlocked");
		}
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<PostingDraft> forPosting(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		return store.forPosting(postingId).map(reading::render);
	}

}

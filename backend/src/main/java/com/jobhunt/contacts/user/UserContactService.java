package com.jobhunt.contacts.user;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.jobhunt.contacts.Contact;
import com.jobhunt.contacts.ContactOrigin;
import com.jobhunt.contacts.extract.FoundContact;
import com.jobhunt.contacts.store.ContactFields;
import com.jobhunt.contacts.store.ContactStore;
import com.jobhunt.sourcing.ContactKind;
import com.jobhunt.sourcing.PostingQueries;
import com.jobhunt.sourcing.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The user's contact writes (CAP-4): add, edit and delete a contact of any origin, and mark a posting "not found" or
 * undo it. Allowed only while the posting is qualifying (AD-16); every write but the undo counts as contact activity.
 */
@Service
class UserContactService {

	private static final Logger log = LoggerFactory.getLogger(UserContactService.class);

	private final ContactStore store;

	private final PostingQueries postings;

	private final Clock clock;

	UserContactService(ContactStore store, PostingQueries postings, Clock clock) {
		this.store = store;
		this.postings = postings;
		this.clock = clock;
	}

	/** Adds a {@code USER} contact and clears "not found". */
	@Transactional
	Contact add(UUID postingId, ContactRequest request) {
		requireQualifying(postingId);
		ContactFields fields = ContactInput.fields(request);
		requireNew(postingId, fields, null);
		Contact contact = store.insert(postingId, ContactOrigin.USER, null, fields, clock.instant());
		store.clearNotFound(postingId);
		log.info("Posting {}: user added contact {}", postingId, contact.id());
		return contact;
	}

	@Transactional
	Contact edit(UUID contactId, ContactRequest request) {
		Contact contact = store.find(contactId).orElseThrow(() -> contactNotFound(contactId));
		requireQualifying(contact.postingId());
		ContactFields fields = ContactInput.fields(request);
		requireNew(contact.postingId(), fields, contactId);
		if (contact.origin() != ContactOrigin.USER) {
			// A value edited away stays away when the step runs again.
			List<String> removed = new ArrayList<>(keys(contact.email(), contact.phone()));
			removed.removeAll(keys(fields.email(), fields.phone()));
			store.suppress(contact.postingId(), removed, clock.instant());
		}
		Contact edited = store.update(contactId, fields, clock.instant()).orElseThrow(() -> contactNotFound(contactId));
		log.info("Posting {}: user edited {} contact {}", contact.postingId(), contact.origin(), contactId);
		return edited;
	}

	@Transactional
	void delete(UUID contactId) {
		Contact contact = store.find(contactId).orElseThrow(() -> contactNotFound(contactId));
		requireQualifying(contact.postingId());
		if (!store.delete(contactId, clock.instant())) {
			throw contactNotFound(contactId);
		}
		if (contact.origin() != ContactOrigin.USER) {
			// The step would find it again when the posting comes back to SCORED (Restore, Retry).
			store.suppress(contact.postingId(), keys(contact.email(), contact.phone()), clock.instant());
		}
		log.info("Posting {}: user deleted {} contact {}", contact.postingId(), contact.origin(), contactId);
	}

	/** Marks "not found"; 409 when the posting has contacts, since then one was found. */
	@Transactional
	void markNotFound(UUID postingId) {
		requireQualifying(postingId);
		if (!store.forPosting(postingId).isEmpty()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"The posting has contacts; delete them before marking it not found.");
		}
		store.setNotFound(postingId, clock.instant());
	}

	@Transactional
	void undoNotFound(UUID postingId) {
		requireQualifying(postingId);
		store.clearNotFound(postingId);
	}

	/**
	 * Refuses an email or phone the posting already has on another contact, in any origin, compared as the step
	 * compares them.
	 * @param except the contact being edited, or {@code null}
	 */
	private void requireNew(UUID postingId, ContactFields fields, UUID except) {
		List<String> problems = new ArrayList<>();
		List<Contact> others = store.forPosting(postingId).stream().filter(c -> !c.id().equals(except)).toList();
		List<String> recorded = others.stream().flatMap(c -> keys(c.email(), c.phone()).stream()).toList();
		if (fields.email() != null && recorded.contains(FoundContact.key(ContactKind.EMAIL, fields.email()))) {
			problems.add("Email is already recorded for this posting.");
		}
		if (fields.phone() != null && recorded.contains(FoundContact.key(ContactKind.PHONE, fields.phone()))) {
			problems.add("Phone is already recorded for this posting.");
		}
		if (!problems.isEmpty()) {
			throw new ContactInput.InvalidContactException(String.join(" ", problems));
		}
	}

	private static List<String> keys(String email, String phone) {
		List<String> keys = new ArrayList<>();
		if (email != null) {
			keys.add(FoundContact.key(ContactKind.EMAIL, email));
		}
		if (phone != null) {
			keys.add(FoundContact.key(ContactKind.PHONE, phone));
		}
		return keys;
	}

	private void requireQualifying(UUID postingId) {
		Objects.requireNonNull(postingId, "postingId");
		Stage stage = postings.stageOf(postingId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No posting with id " + postingId));
		if (!stage.qualifying()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"Contacts can be changed only on a qualifying posting; this one is " + stage + ".");
		}
	}

	private static ResponseStatusException contactNotFound(UUID contactId) {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "No contact with id " + contactId);
	}

}

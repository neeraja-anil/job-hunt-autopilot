package com.jobhunt.contacts.store;

import java.time.Clock;
import java.util.Objects;
import java.util.UUID;

import com.jobhunt.contacts.ContactActivity;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link ContactActivity} on the contacts store. */
@Service
class ContactActivityService implements ContactActivity {

	private final ContactStore store;

	private final Clock clock;

	ContactActivityService(ContactStore store, Clock clock) {
		this.store = store;
		this.clock = clock;
	}

	@Override
	@Transactional
	public void touch(UUID postingId) {
		store.touch(Objects.requireNonNull(postingId, "postingId"), clock.instant());
	}

}

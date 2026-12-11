package com.jobhunt.contacts;

import java.util.List;

/**
 * A posting's contacts as the detail page shows them.
 * @param contacts published first, then extracted, then the user's, each oldest first
 * @param notFound the user marked that no contact could be found
 * @param purged retention deleted the posting's contact details 90 days after its last activity, and nothing has
 * happened since
 */
public record PostingContactsView(List<Contact> contacts, boolean notFound, boolean purged) {

	public PostingContactsView {
		contacts = List.copyOf(contacts);
	}

}

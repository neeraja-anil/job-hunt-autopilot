package com.jobhunt.drafting.user;

import java.util.Map;
import java.util.UUID;

import com.jobhunt.contacts.Contact;
import com.jobhunt.contacts.ContactQueries;
import com.jobhunt.drafting.PostingDraft;
import com.jobhunt.drafting.engine.FirstNames;
import com.jobhunt.drafting.template.Placeholders;

import org.springframework.stereotype.Component;

/**
 * A stored draft as it is read or sent: its {@code {first_name}} filled from the posting's current first contact with
 * a name ({@link FirstNames#of}), so the stored text holds no name and a kept draft never greets an old contact. The
 * user's edited body is their own text and is left as written.
 */
@Component
class DraftReading {

	private final ContactQueries contacts;

	DraftReading(ContactQueries contacts) {
		this.contacts = contacts;
	}

	PostingDraft render(PostingDraft draft) {
		return draft.withGeneratedBody(Placeholders.fill(draft.generatedBody(),
				Map.of(Placeholders.FIRST_NAME, FirstNames.of(contactName(draft.postingId())))));
	}

	private String contactName(UUID postingId) {
		return contacts.ofPosting(postingId)
			.contacts()
			.stream()
			.map(Contact::name)
			.filter(name -> name != null && !name.isBlank())
			.findFirst()
			.orElse(null);
	}

}

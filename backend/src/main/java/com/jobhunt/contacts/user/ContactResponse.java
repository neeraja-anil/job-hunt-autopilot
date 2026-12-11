package com.jobhunt.contacts.user;

import java.util.UUID;

import com.jobhunt.contacts.Contact;
import com.jobhunt.contacts.ContactOrigin;
import io.swagger.v3.oas.annotations.media.Schema;

/** A contact as stored, after the user's add or edit. */
record ContactResponse(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID postingId,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) ContactOrigin origin,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "The source that published it; null unless PUBLISHED") String sourceName,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String name,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String role,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String profileUrl,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String email,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "Plain text; never a tel: or WhatsApp link") String phone) {

	static ContactResponse of(Contact contact) {
		return new ContactResponse(contact.id(), contact.postingId(), contact.origin(), contact.sourceName(),
				contact.name(), contact.role(), contact.profileUrl(), contact.email(), contact.phone());
	}

}

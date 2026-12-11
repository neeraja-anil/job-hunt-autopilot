package com.jobhunt.inbox.postings;

import java.util.UUID;

import com.jobhunt.contacts.ContactOrigin;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One hiring contact of a posting. Its email and phone are shown as plain text: never {@code mailto:}, {@code tel:}
 * or WhatsApp links (AD-20).
 * @param origin {@code PUBLISHED} by a source, {@code EXTRACTED} from the description, or entered by the {@code USER}
 * @param sourceName the source that published it; {@code null} unless {@code PUBLISHED}
 * @param profileUrl an {@code https://} profile link, opened in a new tab; {@code null} when none
 */
public record InboxContact(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) ContactOrigin origin,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "The source that published it; null unless PUBLISHED") String sourceName,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String name,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String role,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "An https:// link; null when none") String profileUrl,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "Lower-cased; plain text, never a mailto: link") String email,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "Digits with an optional leading +; plain text, never a tel: or WhatsApp link") String phone) {
}

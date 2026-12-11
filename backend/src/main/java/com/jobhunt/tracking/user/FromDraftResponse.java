package com.jobhunt.tracking.user;

import com.jobhunt.drafting.DraftCompose.Compose;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The recorded application and the Gmail compose URL to open. Nothing was sent.
 * @param created {@code true} when this call recorded the application; {@code false} when it was the draft's open one
 */
record FromDraftResponse(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) TrackerApplicationDetail application,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "https://mail.google.com/mail/?view=cm&fs=1[&to=…]&su=…[&body=…], to open in a new tab; no to when noContactEmail") String composeUrl,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The body was too long for the URL and is left out: copy body to the clipboard for the user to paste") boolean copyBody,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "The posting's current first contact email; null when it has none now") String to,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The posting has no contact email now (only possible for the draft's existing application): the URL has no recipient, so tell the user to add one") boolean noContactEmail,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String subject,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The body compose uses: the user's edit, else the generated text") String body,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "This call recorded the application; false when it returned the draft's open one") boolean created) {

	static FromDraftResponse of(TrackerApplicationDetail application, Compose compose, boolean created) {
		return new FromDraftResponse(application, compose.url(), compose.copyBody(), compose.to(), compose.to() == null,
				compose.subject(), compose.body(), created);
	}

}

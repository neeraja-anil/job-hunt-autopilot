package com.jobhunt.inbox.postings;

import java.time.LocalDate;
import java.util.UUID;

import com.jobhunt.tracking.ApplicationStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The posting's application, as its page shows it: "Applied &lt;date&gt; · &lt;status&gt;", linking to the tracker.
 * @param appliedAt the IST date applied
 */
public record InboxApplication(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, format = "date",
				description = "The IST date applied") LocalDate appliedAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) ApplicationStatus status,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Sent from the posting's draft with Open in Gmail") boolean fromDraft) {
}

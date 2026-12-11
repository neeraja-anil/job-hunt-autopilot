package com.jobhunt.pipeline.run;

import com.jobhunt.sourcing.PastedPosting;
import com.jobhunt.sourcing.PostingIntake;
import com.jobhunt.sourcing.WorkMode;
import io.swagger.v3.oas.annotations.media.Schema;

/** A job the user pasted (CAP-11): the fields they filled in and the description they copied. Nothing is fetched. */
record PasteRequest(
		@Schema(types = { "string", "null" }, maxLength = PostingIntake.MAX_URL,
				description = "The job's page, http(s) only; never fetched. Absent or blank for a text-only paste") String url,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = PostingIntake.MAX_FIELD) String title,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = PostingIntake.MAX_FIELD) String company,
		@Schema(types = { "string", "null" }, maxLength = PostingIntake.MAX_FIELD) String location,
		@Schema(types = { "string", "null" }, allowableValues = { "REMOTE", "HYBRID", "ONSITE", "UNKNOWN" },
				description = "Absent means UNKNOWN") WorkMode workMode,
		@Schema(types = { "string", "null" }, maxLength = PostingIntake.MAX_SALARY,
				description = "The stated pay, as text") String salaryText,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = PostingIntake.MAX_DESCRIPTION,
				description = "The full description as copied: plain text, or HTML (its tags are stripped)") String description) {

	PastedPosting pasted() {
		return new PastedPosting(url, title, company, location, workMode, salaryText, description);
	}

}

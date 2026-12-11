package com.jobhunt.ats.scan;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/** One format check on the resume's extracted text, passed or failed. */
record AtsFormatCheckView(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) AtsFormatCheck check,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "The check, in words") String label,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean pass,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "HEADINGS only: the sections with no heading (Summary, Skills, Experience, "
						+ "Education), in that order; empty for the other checks and when every section is found")
		List<String> missing) {

	AtsFormatCheckView {
		missing = List.copyOf(missing);
	}

}

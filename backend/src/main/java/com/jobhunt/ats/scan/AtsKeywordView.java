package com.jobhunt.ats.scan;

import io.swagger.v3.oas.annotations.media.Schema;

/** One keyword the description mentions, found in the resume or missing from it. */
record AtsKeywordView(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String term,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minimum = "1", maximum = "3",
				description = "3 must-have, 2 strong, 1 nice to have") int weight,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Whether the term or an alias is in the resume's extracted text") boolean found) {
}

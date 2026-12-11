package com.jobhunt.pipeline.run;

import com.jobhunt.sourcing.PostingIntake;
import io.swagger.v3.oas.annotations.media.Schema;

/** @param description the full description the user copied, for a posting that has only a preliminary score */
record AttachDescriptionRequest(@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
		maxLength = PostingIntake.MAX_DESCRIPTION,
		description = "The full description as copied: plain text, or HTML (its tags are stripped)") String description) {
}

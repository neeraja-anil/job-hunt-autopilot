package com.jobhunt.ats.scan;

import com.jobhunt.sourcing.PostingIntake;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A pasted job description to scan, never stored or logged.
 * @param description any job description, as pasted
 * @param resume the resume version's SHA-256; {@code null} for the latest
 */
record AtsScanRequest(@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
		maxLength = PostingIntake.MAX_DESCRIPTION,
		description = "Any job description, as pasted; never stored or logged") String description,
		@Schema(types = { "string", "null" }, pattern = "^[0-9a-f]{64}$",
				description = "The resume version's SHA-256; the latest version when absent") String resume) {

	/** Keeps the pasted text out of any log line that prints the request. */
	@Override
	public String toString() {
		return "AtsScanRequest[description=(" + (description == null ? 0 : description.length()) + " characters), resume="
				+ resume + "]";
	}

}

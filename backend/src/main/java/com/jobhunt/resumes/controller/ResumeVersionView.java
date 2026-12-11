package com.jobhunt.resumes.controller;

import java.time.OffsetDateTime;

import com.jobhunt.platform.Ist;
import com.jobhunt.resumes.ResumeVersion;
import io.swagger.v3.oas.annotations.media.Schema;

/** One stored resume version, as the Resumes screen lists it. */
record ResumeVersionView(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, pattern = "^[0-9a-f]{64}$",
				description = "The SHA-256 of the file, which names the version") String hash,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = ResumeVersion.MAX_LABEL) String label,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The uploaded file's name") String fileName,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "In bytes") long sizeBytes,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "2026-11-04T09:12:00+05:30",
				description = "When it was first uploaded, in IST") OffsetDateTime uploadedAt) {

	static ResumeVersionView of(ResumeVersion version) {
		return new ResumeVersionView(version.hash(), version.label(), version.fileName(), version.sizeBytes(),
				version.uploadedAt().atZone(Ist.ZONE).toOffsetDateTime());
	}

}

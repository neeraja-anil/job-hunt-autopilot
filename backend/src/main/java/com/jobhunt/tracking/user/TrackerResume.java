package com.jobhunt.tracking.user;

import java.time.OffsetDateTime;

import com.jobhunt.platform.Ist;
import com.jobhunt.resumes.ResumeVersion;
import io.swagger.v3.oas.annotations.media.Schema;

/** The resume version an application was sent with, as its page shows it; opened at {@code /api/resumes/{hash}}. */
record TrackerResume(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, pattern = "^[0-9a-f]{64}$") String hash,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String label,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "2026-11-04T09:12:00+05:30",
				description = "When it was uploaded, in IST") OffsetDateTime uploadedAt) {

	static TrackerResume of(ResumeVersion version) {
		return new TrackerResume(version.hash(), version.label(),
				version.uploadedAt().atZone(Ist.ZONE).toOffsetDateTime());
	}

}

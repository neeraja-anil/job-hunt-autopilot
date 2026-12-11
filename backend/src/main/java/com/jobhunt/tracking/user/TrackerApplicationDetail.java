package com.jobhunt.tracking.user;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.jobhunt.platform.Ist;
import com.jobhunt.resumes.ResumeVersion;
import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.tracking.ApplicationChannel;
import com.jobhunt.tracking.ApplicationStatus;
import com.jobhunt.tracking.store.ApplicationRow;
import com.jobhunt.tracking.store.StatusChange;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One application with every field and its status history.
 * @param resume the version {@code resumeHash} names; absent when none was recorded
 * @param history newest first
 * @param contactsRemoved retention cleared the contact details 90 days after the latest status change, and none has
 * been entered since
 */
record TrackerApplicationDetail(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }, format = "uuid",
				description = "The linked posting; null when it matches none") UUID postingId,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String company,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String title,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "An http(s) link to the job; null when none") String jobUrl,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) WorkMode workMode,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String location,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, format = "date",
				description = "The IST date applied") LocalDate appliedAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) ApplicationChannel channel,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "The resume version sent; null when none was recorded") String resumeHash,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(
				description = "The resume version sent, with its label and upload time; absent when none was recorded") TrackerResume resume,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String contactName,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String contactRole,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "Lower-cased; plain text, never a mailto: link") String contactEmail,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "Plain text, never a tel: or WhatsApp link") String contactPhone,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "The user found no hiring contact") boolean contactNotFound,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Contact details were removed 90 days after the latest status change, and there are none now") boolean contactsRemoved,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) ApplicationStatus status,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "2026-11-04T09:12:00+05:30",
				description = "When it was added, in IST") OffsetDateTime createdAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Newest first") List<TrackerStatusChange> history,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }, format = "uuid",
				description = "The draft it was sent from (Open in Gmail); null otherwise") UUID draftId,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Sent from a draft and still Applied, so \"Undo applied\" is offered") boolean undoable,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }, format = "date",
				description = "The IST date a reply came; null when none is recorded") LocalDate replyReceivedAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "Who replied; null when no reply is recorded") String repliedBy) {

	/** @param resume the version {@code row.resumeHash()} names; {@code null} when none */
	static TrackerApplicationDetail of(ApplicationRow row, List<StatusChange> history, ResumeVersion resume) {
		var fields = row.fields();
		return new TrackerApplicationDetail(row.id(), row.postingId(), fields.company(), fields.title(),
				fields.jobUrl(), fields.workMode(), fields.location(), fields.appliedAt(), fields.channel(),
				row.resumeHash(), resume == null ? null : TrackerResume.of(resume), fields.contactName(), fields.contactRole(), fields.contactEmail(),
				fields.contactPhone(), fields.contactNotFound(), row.contactsRemoved(), row.status(),
				row.createdAt().atZone(Ist.ZONE).toOffsetDateTime(),
				history.stream().map(TrackerStatusChange::of).toList(), row.draftId(),
				row.draftId() != null && row.status() == ApplicationStatus.APPLIED, row.replyReceivedAt(),
				row.repliedBy());
	}

}

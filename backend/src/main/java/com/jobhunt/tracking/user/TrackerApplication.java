package com.jobhunt.tracking.user;

import java.time.LocalDate;
import java.util.UUID;

import com.jobhunt.contacts.ReferralProgress;
import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.tracking.ApplicationChannel;
import com.jobhunt.tracking.ApplicationStatus;
import com.jobhunt.tracking.store.ApplicationRow;
import io.swagger.v3.oas.annotations.media.Schema;

/** One application as the tracker list shows it. */
record TrackerApplication(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }, format = "uuid",
				description = "The linked posting; null when it matches none") UUID postingId,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String company,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String title,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String jobUrl,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) WorkMode workMode,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String location,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, format = "date",
				description = "The IST date applied") LocalDate appliedAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) ApplicationChannel channel,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) ApplicationStatus status,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String contactName,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "Plain text, never a mailto: link") String contactEmail,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }, format = "date",
				description = "The IST date a reply came; null when none is recorded") LocalDate replyReceivedAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "Who replied; null when no reply is recorded") String repliedBy,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				allowableValues = { "PICKED", "REQUESTED", "REFERRED", "DECLINED" },
				description = "How far the linked posting's referral candidates have got, the furthest winning; null when it has none") ReferralProgress referral) {

	static TrackerApplication of(ApplicationRow row, ReferralProgress referral) {
		var fields = row.fields();
		return new TrackerApplication(row.id(), row.postingId(), fields.company(), fields.title(), fields.jobUrl(),
				fields.workMode(), fields.location(), fields.appliedAt(), fields.channel(), row.status(),
				fields.contactName(), fields.contactEmail(), row.replyReceivedAt(), row.repliedBy(), referral);
	}

}

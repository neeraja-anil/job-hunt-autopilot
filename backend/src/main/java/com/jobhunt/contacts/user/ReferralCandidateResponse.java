package com.jobhunt.contacts.user;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.jobhunt.contacts.ReferralCandidate;
import com.jobhunt.contacts.ReferralState;
import com.jobhunt.platform.Ist;
import io.swagger.v3.oas.annotations.media.Schema;

/** A referral candidate as stored, after the user's write. */
record ReferralCandidateResponse(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID postingId,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String role,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String profileUrl,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }) String notes,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) ReferralState state,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "When the state was set, in IST") OffsetDateTime stateChangedAt) {

	static ReferralCandidateResponse of(ReferralCandidate candidate) {
		return new ReferralCandidateResponse(candidate.id(), candidate.postingId(), candidate.name(), candidate.role(),
				candidate.profileUrl(), candidate.notes(), candidate.state(),
				candidate.stateChangedAt().atZone(Ist.ZONE).toOffsetDateTime());
	}

}
